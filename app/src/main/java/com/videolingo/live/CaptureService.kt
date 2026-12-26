package com.videolingo.live

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.media.*
import android.media.projection.*
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.nl.translate.*
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit
import java.util.concurrent.ArrayBlockingQueue
import kotlin.math.abs

class CaptureService : Service() {
    companion object { @Volatile var active=false; private set; private const val CHANNEL="live"; private const val RATE=16000 }
    private val main=Handler(Looper.getMainLooper())
    private val queue=ArrayBlockingQueue<Utterance>(3)
    private var projection:MediaProjection?=null
    private var recorder:AudioRecord?=null
    private var overlay:Floating?=null
    private var extended=false
    private var small=false
    private var autoTier=false
    private var historyOffset=0L
    private var glossary=""
    private var mtReady=false

    private var ocrEngine:OcrEngine?=null
    private var captureThread:Thread?=null
    private var translateThread:Thread?=null
    private var speechThread:Thread?=null
    private data class AudioChunk(val start:Long,val end:Long,val pcm:ShortArray)
    private val audioQueue=ArrayBlockingQueue<AudioChunk>(2)
    @Volatile private var running=false
    private var cleaned=false
    private var startMs=0L
    private var keepHistory=false
    @Volatile private var lastStatus=""
    private fun diagnostic(value:String){lastStatus=value;LiveState.capture=value;getSharedPreferences("diagnostics",MODE_PRIVATE).edit().putString("last",value).apply()}
    private fun elapsed()=(SystemClock.elapsedRealtime()-startMs).coerceAtLeast(0)
    private val callback=object:MediaProjection.Callback(){
        override fun onStop(){shutdown()}
        override fun onCapturedContentResize(width:Int,height:Int){ocrEngine?.resize(width,height)}
    }
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="STOP"){shutdown();return START_NOT_STICKY}
        if(running || cleaned)return START_NOT_STICKY
        try{
            val nm=getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL,"视频翻译服务",NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,1,Intent(this,CaptureService::class.java).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE)
            val open=PendingIntent.getActivity(this,2,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
            val notification=Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("VideoLingo 正在翻译（音频或画面）").setContentText("随时停止采集").setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null,"停止翻译",stop).build()).build()
            startForeground(100,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            require(intent!=null&&Settings.canDrawOverlays(this))
            val lang=intent.getStringExtra("lang")?:error("缺少语言")
            val ocr=intent.getBooleanExtra("ocr",false)
            val bilingual=intent.getBooleanExtra("bilingual",true)
            require(lang in listOf("auto","ja","en","ko","zh"))
            LiveState.reset()
            extended=intent.getBooleanExtra("extended",false)
            small=intent.getBooleanExtra("small",false)
            autoTier=intent.getBooleanExtra("autoTier",true)
            mtReady=intent.getBooleanExtra("mtReady",false)
            glossary=getSharedPreferences("appearance",MODE_PRIVATE).getString("terms","").orEmpty()
            @Suppress("DEPRECATION") val grant=intent.getParcelableExtra<Intent>("grant")?:error("缺少系统授权")
            val p=getSystemService(MediaProjectionManager::class.java).getMediaProjection(intent.getIntExtra("result",0),grant)?:error("系统授权无效")
            projection=p;p.registerCallback(callback,main)
            overlay=Floating(this,intent){shutdown()}
            getSharedPreferences("diagnostics",MODE_PRIVATE).edit().remove("last").apply()
            startMs=SystemClock.elapsedRealtime()
            keepHistory=intent.getBooleanExtra("history",false)
            if(keepHistory) historyOffset=History.read(this).maxOfOrNull{it.end}?.plus(1000L)?:0L
            running=true;active=true
            translateThread=Thread{translateLoop(bilingual)}.also{it.start()}
            if(ocr){
                val wm=getSystemService(WindowManager::class.java)
                val point=Point()
                @Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(point)
                LiveState.capture="OCR 屏幕采集";LiveState.speech="等待画面文字"
                val engine=OcrEngine(p,lang,resources.displayMetrics.densityDpi,{elapsed()},{LiveState.speech="OCR · "+it.lang;enqueue(it)},{LiveState.speech=it;display(it)})
                ocrEngine=engine;engine.start(point.x,point.y)
                display("等待画面底部字幕…")
            }else{
                val config=AudioPlaybackCaptureConfiguration.Builder(p).addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
                val r=openRecorder(config)
                recorder=r
                diagnostic("音频采集已启动："+r.sampleRate+"Hz，"+r.channelCount+"声道；等待模型加载")
                speechThread=Thread{speechLoop(lang)}.also{it.start()}
                captureThread=Thread{captureLoop(r)}.also{it.start()}
            }
        }catch(e:Exception){diagnostic("启动失败："+e.message);Toast.makeText(this,"启动失败："+(e.message?:e.javaClass.simpleName),Toast.LENGTH_LONG).show();shutdown()}
        return START_NOT_STICKY
    }
    private fun openRecorder(config:AudioPlaybackCaptureConfiguration):AudioRecord {
        var last="未知错误"
        for((rate,mask) in listOf(48000 to AudioFormat.CHANNEL_IN_STEREO,48000 to AudioFormat.CHANNEL_IN_MONO,16000 to AudioFormat.CHANNEL_IN_MONO,44100 to AudioFormat.CHANNEL_IN_STEREO,44100 to AudioFormat.CHANNEL_IN_MONO)){
            var candidate:AudioRecord?=null
            try{
                val size=AudioRecord.getMinBufferSize(rate,mask,AudioFormat.ENCODING_PCM_16BIT)
                require(size>0){"缓冲区不可用"}
                val r=AudioRecord.Builder().setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(maxOf(size*2,rate*2)).setAudioPlaybackCaptureConfig(config).build()
                candidate=r
                require(r.state==AudioRecord.STATE_INITIALIZED){"初始化失败"}
                r.startRecording();require(r.recordingState==AudioRecord.RECORDSTATE_RECORDING){"录音启动失败"}
                return r
            }catch(e:Exception){last=e.message?:e.javaClass.simpleName;runCatching{candidate?.release()}}
        }
        error("所有音频格式均无法启动："+last)
    }
    override fun onConfigurationChanged(newConfig:android.content.res.Configuration){
        super.onConfigurationChanged(newConfig)
        overlay?.resize()
    }
    private fun display(s:String){main.post{if(running)overlay?.show(s)}}
    private fun enqueue(u:Utterance){if(running&&u.text.isNotBlank()){if(!queue.offer(u)){queue.poll();queue.offer(u)}}}
    private fun captureLoop(r:AudioRecord){
        try{
            val converter=PcmConverter(r.sampleRate,r.channelCount)
            val raw=ShortArray(maxOf(1,r.sampleRate/10)*r.channelCount)
            var blocks=0;var quiet=0;var dropped=0;var missed=0
            val initial=elapsed()
            val vad=SpeechFrames(extended){u->
                val item=AudioChunk(initial+u.startMs,initial+u.endMs,u.samples)
                if(!audioQueue.offer(item)){audioQueue.poll();dropped++;audioQueue.offer(item)}
            }
            while(running){
                val count=r.read(raw,0,raw.size,AudioRecord.READ_BLOCKING)
                if(count<0)error("音频读取失败 "+count)
                if(count==0){if(++missed>100)error("未收到音频缓冲区");Thread.sleep(10);continue}
                missed=0
                val pcm=converter.convert(raw,count);if(pcm.isEmpty())continue
                val energy=pcm.sumOf{abs(it.toInt()).toLong()}/pcm.size
                LiveState.level(pcm)
                blocks++
                quiet=if(energy<35)quiet+1 else 0
                if(blocks%5==0){
                    LiveState.capture=if(quiet>=40)"连续静音 · 请检查播放或改用 OCR" else
                        "${r.sampleRate} Hz · 音量 ${LiveState.volume}/100 · 等待 ${audioQueue.size} · 丢段 $dropped"
                }
                if(quiet==40)display("连续静音。请确认视频在播放，应用也可能限制内录。可停止后切换 OCR。")
                vad.feed(pcm)
            }
        }catch(e:Exception){if(running)main.post{diagnostic("采集失败 · "+e.message);shutdown()}}
        finally{runCatching{r.release()}}
    }
    private fun speechLoop(lang:String){
        var engine:WhisperEngine?=null
        try{
            val clean=SpeechFrames.Cleaner()
            fun open():WhisperEngine{
                val model=if(small)"Small" else "Base"
                LiveState.speech="载入 Whisper $model"
                return WhisperEngine(VoiceAssets.voice(this,small))
            }
            engine=try{open()}catch(e:Exception){if(!small)throw e;small=false;open()}
            LiveState.speech="模型就绪，等待语音"
            display("已就绪，请播放视频")
            var slow=0
            while(running){
                val u=audioQueue.take();if(!running)break
                val start=elapsed()
                val result=engine!!.recognize(u.pcm,lang)
                val latency=elapsed()-start
                if(!running)break
                val detected=Detected.resolve(lang,result.lang,result.text)
                LiveState.speech=(if(small)"Small" else "Base")+" · $detected · ${latency}ms"
                val text=clean.clean(result.text,u.start,u.end)
                if(text.isNotBlank()){
                    if(detected in listOf("ja","en","ko","zh"))enqueue(Utterance(u.start,u.end,text,detected))
                    else display("检测为 $detected，若为日语请手动锁定日语")
                }
                if(small && autoTier){
                    val hot=getSystemService(PowerManager::class.java).currentThermalStatus>=PowerManager.THERMAL_STATUS_MODERATE
                    slow=if(latency>3000 || audioQueue.isNotEmpty())slow+1 else 0
                    if(hot || slow>=2){
                        getSharedPreferences("diagnostics",MODE_PRIVATE).edit().putLong("smallTime",latency).apply()
                        engine!!.close();small=false;engine=open()
                        LiveState.speech="发热或识别积压，已切回 Base"
                    }
                }
            }
        }catch(e:InterruptedException){}catch(e:Exception){engineError(e)}catch(e:LinkageError){engineError(e)}
        finally{engine?.close()}
    }
    private fun engineError(e:Throwable){if(running)main.post{
        LiveState.speech="Whisper 失败 · "+e.message
        Toast.makeText(this,LiveState.speech,Toast.LENGTH_LONG).show();shutdown()
    }}
    private fun translateLoop(bilingual:Boolean){
        val translators=mutableMapOf<String,Translator>()
        var local:Japanese?=null
        var failed=false
        val missing=mutableSetOf<String>()
        try{
            while(running){
                val u=queue.take();if(!running)break
                val name=when(u.lang){"ja"->"日语";"zh"->"中文";"en"->"英语";else->"韩语"}
                val begin=elapsed()
                try{
                    var route="ML Kit"
                    val result=when{
                        u.lang=="zh"->{route="中文直显";u.text}
                        u.lang=="ja" && mtReady && !failed->{
                            route="日中离线"
                            try{
                                if(local==null)local=Japanese(VoiceAssets.mtDir(this))
                                local!!.translate(u.text)
                            }catch(e:InterruptedException){throw e}
                            catch(e:LinkageError){failed=true;throw IllegalStateException("本机运行库不可用",e)}
                            catch(e:Exception){failed=true;throw e}
                        }
                        else->{
                            if(u.lang in missing)error("请准备语言包后重启翻译")
                            val t=translators.getOrPut(u.lang){Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(u.lang).setTargetLanguage(TranslateLanguage.CHINESE).build())}
                            try{Tasks.await(t.translate(u.text),8,TimeUnit.SECONDS)}
                            catch(e:java.util.concurrent.ExecutionException){missing.add(u.lang);error("请准备对应语言包")}
                        }
                    }
                    if(!running)break
                    val zh=if(u.lang=="ja")Glossary.correct(u.text,result,glossary)else result
                    if(zh.isBlank())error("空译文")
                    LiveState.lastDelay=(elapsed()-u.end).coerceAtLeast(0)
                    LiveState.translation="$route · 翻译 ${elapsed()-begin}ms · 段尾至输出 ${LiveState.lastDelay}ms"
                    display("[$name] "+if(bilingual && u.lang!="zh")u.text+"\n"+zh else zh)
                    if(keepHistory)History.add(this,Caption(historyOffset+u.start,historyOffset+u.end,u.text,zh,u.lang))
                }catch(e:InterruptedException){break}
                catch(e:Exception){if(running){
                    LiveState.translation="$name · "+(e.message?:e.javaClass.simpleName)
                    display("[$name · 仅原文，检查语言包] "+u.text)
                }}
            }
        }catch(e:InterruptedException){}finally{runCatching{local?.close()};translators.values.forEach{runCatching{it.close()}}}
    }
    private fun shutdown(){if(cleaned)return;cleaned=true;running=false;getSharedPreferences("diagnostics",MODE_PRIVATE).edit().putString("last",LiveState.summary()).apply();active=false;queue.clear();audioQueue.clear();speechThread?.interrupt();translateThread?.interrupt();ocrEngine?.stop();ocrEngine=null;runCatching{recorder?.stop()};captureThread?.interrupt();if(captureThread==null)runCatching{recorder?.release()};recorder=null;runCatching{projection?.unregisterCallback(callback)};runCatching{projection?.stop()};projection=null;runCatching{overlay?.close()};overlay=null;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
    override fun onDestroy(){shutdown();super.onDestroy()}
}
