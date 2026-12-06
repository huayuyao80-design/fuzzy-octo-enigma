package com.videolingo.live

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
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
    private val queue=ArrayBlockingQueue<String>(2)
    private var projection: MediaProjection?=null
    private var recorder: AudioRecord?=null
    private var overlay: TextView?=null
    private var captureThread: Thread?=null
    private var networkThread: Thread?=null
    @Volatile private var running=false
    private var cleaned=false
    private val callback=object: MediaProjection.Callback(){ override fun onStop(){ shutdown() } }
    override fun onBind(intent: Intent?): IBinder?=null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if(intent?.action=="STOP") { shutdown(); return START_NOT_STICKY }
        if(running) return START_NOT_STICKY
        try {
            val nm=getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL,"视频翻译服务",NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,1,Intent(this,CaptureService::class.java).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE)
            val open=PendingIntent.getActivity(this,2,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
            val notification=Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("VideoLingo 正在采集媒体音频").setContentText("点击停止按钮可随时结束").setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null,"停止翻译",stop).build()).build()
            startForeground(100,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            require(intent!=null && Settings.canDrawOverlays(this))
            val lang=intent.getStringExtra("lang") ?: error("缺少语言")
            val bilingual=intent.getBooleanExtra("bilingual",true)
            require(lang in Models.ids && Models.ready(Models.path(filesDir,lang))) { "模型未安装" }
            @Suppress("DEPRECATION") val grant=intent.getParcelableExtra<Intent>("grant") ?: error("缺少系统授权")
            val p=getSystemService(MediaProjectionManager::class.java).getMediaProjection(intent.getIntExtra("result",0),grant) ?: error("系统授权无效")
            projection=p; p.registerCallback(callback,main)
            val config=AudioPlaybackCaptureConfiguration.Builder(p).addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
            val size=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT); require(size>0)
            val r=AudioRecord.Builder().setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(maxOf(size*2, RATE*2)).setAudioPlaybackCaptureConfig(config).build()
            recorder=r; require(r.state==AudioRecord.STATE_INITIALIZED)
            showOverlay(); r.startRecording(); require(r.recordingState==AudioRecord.RECORDSTATE_RECORDING)
            running=true; active=true
            networkThread=Thread { translateLoop(lang,bilingual) }.also { it.start() }
            captureThread=Thread { captureLoop(r,lang) }.also { it.start() }
        } catch(e: Exception) { Toast.makeText(this,"启动失败："+(e.message ?: e.javaClass.simpleName),Toast.LENGTH_LONG).show(); shutdown() }
        return START_NOT_STICKY
    }
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun showOverlay() {
        val v=TextView(this).apply { text="等待视频声音…"; textSize=19f; gravity=Gravity.CENTER; setTextColor(Color.WHITE); setPadding(dp(12),dp(10),dp(12),dp(10)); background=GradientDrawable().apply { setColor(Color.BLACK); cornerRadius=dp(12).toFloat() }; maxLines=6 }
        val lp=WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,PixelFormat.TRANSLUCENT).apply { gravity=Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y=dp(90); alpha=0.76f }
        getSystemService(WindowManager::class.java).addView(v,lp); overlay=v
    }
    private fun display(s:String) { main.post { if(running) overlay?.text=s } }
    private fun captureLoop(r:AudioRecord,lang:String) {
        try {
            display("正在加载本机语音模型…")
            Model(Models.path(filesDir,lang).absolutePath).use { model ->
                Recognizer(model,RATE.toFloat()).use { recognizer ->
                    val pcm=ShortArray(1600); var quiet=0; var samples=0
                    display("等待视频声音…")
                    while(running) {
                        val n=r.read(pcm,0,pcm.size,AudioRecord.READ_BLOCKING)
                        if(n<0) error("音频读取失败 $n")
                        if(n==0)continue
                        val energy=(0 until n).sumOf { abs(pcm[it].toInt()).toLong() }/n
                        quiet=if(energy<35)quiet+1 else 0
                        samples+=n
                        val ended=recognizer.acceptWaveForm(pcm,n)
                        val forced=!ended && samples>=RATE*8
                        if(ended||forced) {
                            val result=if(ended)recognizer.result else recognizer.finalResult
                            val text=JSONObject(result).optString("text").trim()
                            if(forced)recognizer.reset()
                            samples=0
                            if(text.isNotBlank()) { if(!queue.offer(text)){queue.poll();queue.offer(text)} }
                        }
                        if(quiet==80)display("未检测到可采集声音（可能静音或 APP 不允许）")
                    }
                }
            }
        } catch(e:Exception){ if(running)main.post{Toast.makeText(this,"采集或模型失败："+e.message,Toast.LENGTH_LONG).show();shutdown()} }
        catch(e:LinkageError){ if(running)main.post{Toast.makeText(this,"本机识别库加载失败",Toast.LENGTH_LONG).show();shutdown()} }
        finally { runCatching{r.release()} }
    }
    private fun translateLoop(lang:String,bilingual:Boolean) {
        try {
            val translator=Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(lang).setTargetLanguage(TranslateLanguage.CHINESE).build())
            try {
                while(running) {
                    val text=queue.take(); if(!running)break
                    try {
                        val translated=Tasks.await(translator.translate(text),30,TimeUnit.SECONDS)
                        if(translated.isNotBlank())display(if(bilingual)"$text\n$translated" else translated)
                    } catch(e:InterruptedException){break} catch(e:Exception){if(running)display("本机翻译失败，请停止后检查语言模型")}
                }
            } finally { translator.close() }
        } catch(e:InterruptedException){} catch(e:Exception){if(running)display("翻译引擎启动失败")}
    }
    private fun shutdown(){ if(cleaned)return; cleaned=true; running=false; active=false; queue.clear(); networkThread?.interrupt(); runCatching{recorder?.stop()}; captureThread?.interrupt(); if(captureThread==null)runCatching{recorder?.release()}; recorder=null; runCatching{projection?.unregisterCallback(callback)}; runCatching{projection?.stop()}; projection=null; overlay?.let{runCatching{getSystemService(WindowManager::class.java).removeView(it)}}; overlay=null; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    override fun onDestroy(){ shutdown(); super.onDestroy() }
}
