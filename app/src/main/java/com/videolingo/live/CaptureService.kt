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
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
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
    private var overlay:TextView?=null
    private var ocrEngine:OcrEngine?=null
    private var captureThread:Thread?=null
    private var translateThread:Thread?=null
    @Volatile private var running=false
    private var cleaned=false
    private var startMs=0L
    private var keepHistory=false
    @Volatile private var lastStatus=""
    private fun diagnostic(value:String){lastStatus=value;getSharedPreferences("diagnostics",MODE_PRIVATE).edit().putString("last",value).apply()}
    private fun elapsed()=(SystemClock.elapsedRealtime()-startMs).coerceAtLeast(0)
    private val callback=object:MediaProjection.Callback(){
        override fun onStop(){shutdown()}
        override fun onCapturedContentResize(width:Int,height:Int){ocrEngine?.resize(width,height)}
    }
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="STOP"){shutdown();return START_NOT_STICKY}
        if(running)return START_NOT_STICKY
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
            val languages=if(lang=="auto")Models.ids.keys.toList()else listOf(lang)
            require(languages.all{it in Models.ids})
            if(!ocr)require(languages.all{Models.ready(Models.path(filesDir,it))}){"模型未安装"}
            @Suppress("DEPRECATION") val grant=intent.getParcelableExtra<Intent>("grant")?:error("缺少系统授权")
            val p=getSystemService(MediaProjectionManager::class.java).getMediaProjection(intent.getIntExtra("result",0),grant)?:error("系统授权无效")
            projection=p;p.registerCallback(callback,main)
            showOverlay(intent)
            getSharedPreferences("diagnostics",MODE_PRIVATE).edit().clear().apply()
            startMs=SystemClock.elapsedRealtime()
            keepHistory=intent.getBooleanExtra("history",false)
            if(keepHistory)History.clear(this)
            running=true;active=true
            translateThread=Thread{translateLoop(bilingual)}.also{it.start()}
            if(ocr){
                val wm=getSystemService(WindowManager::class.java)
                val point=Point()
                @Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(point)
                val engine=OcrEngine(p,lang,resources.displayMetrics.densityDpi,{elapsed()},{enqueue(it)},{display(it)})
                ocrEngine=engine;engine.start(point.x,point.y)
                display("等待画面底部字幕…")
            }else{
                val config=AudioPlaybackCaptureConfiguration.Builder(p).addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
                val r=openRecorder(config)
                recorder=r
                diagnostic("音频采集已启动："+r.sampleRate+"Hz，"+r.channelCount+"声道；等待模型加载")
                captureThread=Thread{captureLoop(r,languages)}.also{it.start()}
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
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun showOverlay(i:Intent){
        val colors=listOf(Color.WHITE,Color.YELLOW,Color.CYAN)
        val v=TextView(this).apply{text="准备翻译…";textSize=i.getIntExtra("size",20).coerceIn(14,32).toFloat();gravity=Gravity.CENTER;setTextColor(colors[i.getIntExtra("color",0).coerceIn(0,2)]);setPadding(dp(12),dp(10),dp(12),dp(10));background=GradientDrawable().apply{setColor(Color.argb(i.getIntExtra("opacity",80).coerceIn(30,100)*255/100,0,0,0));cornerRadius=dp(12).toFloat()};maxLines=5}
        val lp=WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_SECURE,PixelFormat.TRANSLUCENT).apply{gravity=(if(i.getIntExtra("position",0)==0)Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL;y=dp(80);alpha=0.75f}
        getSystemService(WindowManager::class.java).addView(v,lp);overlay=v
    }
    private fun display(s:String){main.post{if(running)overlay?.text=s}}
    private fun enqueue(u:Utterance){if(running&&u.text.isNotBlank()){if(!queue.offer(u)){queue.poll();queue.offer(u)}}}
    private fun parse(result:String,lang:String):Guess{
        val j=JSONObject(result);val a=j.optJSONArray("result");var total=0.0;val count=a?.length()?:0
        for(k in 0 until count)total+=a!!.getJSONObject(k).optDouble("conf",0.0)
        return Guess(lang,j.optString("text").trim(),if(count==0)0.0 else total/count,count)
    }
    private fun captureLoop(r:AudioRecord,languages:List<String>){
        val models=mutableListOf<Model>();val recognizers=linkedMapOf<String,Recognizer>()
        try{
            display("正在加载本机语音模型…")
            for(l in languages){if(!running)return;val m=Model(Models.path(filesDir,l).absolutePath);models.add(m);val rec=Recognizer(m,RATE.toFloat());rec.setWords(true);recognizers[l]=rec}
            val auto=languages.size>1
            val converter=PcmConverter(r.sampleRate,r.channelCount);val raw=ShortArray(maxOf(1,r.sampleRate/10)*r.channelCount);var quiet=0;var samples=0;var start=elapsed();var blocks=0;var heard=0;var recognized=0
            val chunks=languages.associateWith{mutableListOf<Guess>()}
            display(if(auto)"自动识别声音语言（实验性）…" else "等待视频声音…")
            while(running){
                val read=r.read(raw,0,raw.size,AudioRecord.READ_BLOCKING);if(read<0)error("音频读取失败 "+read);if(read==0)continue
                val pcm=converter.convert(raw,read);val n=pcm.size;if(n==0)continue
                val energy=(0 until n).sumOf{abs(pcm[it].toInt()).toLong()}/n
                quiet=if(energy<35)quiet+1 else 0;samples+=n;blocks++;if(energy>=35)heard++
                if(blocks%20==0)diagnostic("采集 "+r.sampleRate+"Hz/"+r.channelCount+"声道；音频幅度 "+energy+"；有效声音块 "+heard+"/"+blocks+"；已识别段 "+recognized+"；"+if(quiet>=40)"持续静音或来源不允许采集" else "处理中")
                if(auto){
                    for((l,rec) in recognizers)if(rec.acceptWaveForm(pcm,n))chunks.getValue(l).add(parse(rec.result,l))
                    if(samples>=RATE*6){
                        val candidates=recognizers.map{(l,rec)->
                            val list=chunks.getValue(l);list.add(parse(rec.finalResult,l));rec.reset()
                            val words=list.sumOf{it.words};val score=if(words>0)list.sumOf{it.confidence*it.words}/words else 0.0
                            val g=Guess(l,list.joinToString(" "){it.text}.trim(),score,words);list.clear();g
                        }
                        val chosen=CaptionLogic.choose(candidates);val end=elapsed()
                        if(chosen!=null){recognized++;enqueue(Utterance(start,end,chosen.text,chosen.lang))} else if(quiet<60)display("语言判断不确定，请停止后手动选择视频语言")
                        samples=0;start=end
                    }
                }else{
                    val l=languages.first();val rec=recognizers.getValue(l)
                    val ended=rec.acceptWaveForm(pcm,n);val forced=!ended&&samples>=RATE*8
                    if(ended||forced){val g=parse(if(ended)rec.result else rec.finalResult,l);if(forced)rec.reset();val end=elapsed();if(g.text.isNotBlank()){recognized++;enqueue(Utterance(start,end,g.text,l))}else if(energy>=35)display("已收到声音，暂未识别出文字");samples=0;start=end}
                }
                if(quiet==40)display("未检测到可采集声音：请播放视频或更换允许采集的APP")
            }
        }catch(e:Exception){if(running)main.post{diagnostic("采集或模型失败："+e.message);Toast.makeText(this,"采集或模型失败："+e.message,Toast.LENGTH_LONG).show();shutdown()}}
        catch(e:LinkageError){if(running)main.post{diagnostic("本机识别库加载失败："+e.message);Toast.makeText(this,"本机识别库加载失败",Toast.LENGTH_LONG).show();shutdown()}}
        finally{recognizers.values.forEach{runCatching{it.close()}};models.forEach{runCatching{it.close()}};runCatching{r.release()}}
    }
    private fun translateLoop(bilingual:Boolean){
        val translators=mutableMapOf<String,Translator>()
        try{
            while(running){
                val u=queue.take();if(!running)break
                try{
                    val t=translators.getOrPut(u.lang){Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(u.lang).setTargetLanguage(TranslateLanguage.CHINESE).build())}
                    val translated=Tasks.await(t.translate(u.text),30,TimeUnit.SECONDS)
                    if(running&&translated.isNotBlank()){
                        getSharedPreferences("diagnostics",MODE_PRIVATE).edit().putString("translation","已成功翻译至少一段（不保存内容）").apply()
                        val name=when(u.lang){"en"->"英语";"ja"->"日语";else->"韩语"}
                        display("["+name+"] "+if(bilingual)u.text+"\n"+translated else translated)
                        if(keepHistory)History.add(this,Caption(u.start,u.end,u.text,translated,u.lang))
                    }
                }catch(e:InterruptedException){break}catch(e:Exception){if(running){getSharedPreferences("diagnostics",MODE_PRIVATE).edit().putString("translation","翻译失败："+e.javaClass.simpleName).apply();display("本机翻译失败，请检查语言模型")}}
            }
        }catch(e:InterruptedException){}finally{translators.values.forEach{runCatching{it.close()}}}
    }
    private fun shutdown(){if(cleaned)return;cleaned=true;running=false;active=false;queue.clear();translateThread?.interrupt();ocrEngine?.stop();ocrEngine=null;runCatching{recorder?.stop()};captureThread?.interrupt();if(captureThread==null)runCatching{recorder?.release()};recorder=null;runCatching{projection?.unregisterCallback(callback)};runCatching{projection?.stop()};projection=null;overlay?.let{runCatching{getSystemService(WindowManager::class.java).removeView(it)}};overlay=null;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
    override fun onDestroy(){shutdown();super.onDestroy()}
}
