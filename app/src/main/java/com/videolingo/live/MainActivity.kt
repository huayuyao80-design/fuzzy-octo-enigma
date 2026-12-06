package com.videolingo.live

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.*
import android.graphics.Color
import com.google.mlkit.nl.translate.*
import com.google.mlkit.common.model.DownloadConditions

class MainActivity : Activity() {
    private lateinit var language: Spinner
    private lateinit var bilingual: CheckBox
    private lateinit var status: TextView
    private lateinit var start: Button
    private lateinit var install: Button
    private var busy=false
    private var pendingLang:String?=null
    private var pendingBilingual=true
    private val codes=Models.ids.keys.toList()
    private fun lang()=codes[language.selectedItemPosition]
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val page=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(24),dp(36),dp(24),dp(24)); setBackgroundColor(Color.rgb(245,248,252)) }
        setContentView(ScrollView(this).apply{isFillViewport=true;addView(page)})
        fun text(s:String,size:Float=15f)=TextView(this).apply{text=s;textSize=size;setTextColor(Color.rgb(23,40,62));setPadding(0,dp(8),0,dp(8));page.addView(this)}
        fun button(s:String,action:()->Unit)=Button(this).apply{text=s;setOnClickListener{action()};page.addView(this,ViewGroup.LayoutParams(-1,-2))}
        text("VideoLingo Live",29f);text("手机独立离线翻译 · 0.2 开发预览")
        text("选择视频语言，首次导入语音模型并联网下载翻译模型。随后可关闭网络，在其他 APP 上显示中文字幕。")
        language=Spinner(this).apply{adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,arrayOf("英语 → 中文","日语 → 中文","韩语 → 中文"));page.addView(this)}
        bilingual=CheckBox(this).apply{text="显示双语字幕";isChecked=true;page.addView(this)}
        button("1. 打开官方语音模型下载页") { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://alphacephei.com/vosk/models/${Models.ids.getValue(lang())}.zip"))) }
        install=button("2. 导入下载的模型 ZIP") { if(!busy&&!CaptureService.active){ pendingLang=lang();startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="*/*";addCategory(Intent.CATEGORY_OPENABLE)},20) } }
        button("3. 授权悬浮字幕") { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName"))) }
        start=button("4. 准备翻译模型并开始") { prepare() }
        button("停止翻译") { stopService(Intent(this,CaptureService::class.java));status.text="已请求停止" }
        status=text("等待操作")
        text("系统录音和投屏授权仅用于允许捕获的媒体音频，不读取麦克风或屏幕画面。不保存音频。部分 APP 禁止采集，无法保证所有平台可用。首次翻译模型下载依赖 Google 模型服务及网络。")
    }
    private fun setBusy(v:Boolean){busy=v;start.isEnabled=!v;install.isEnabled=!v;language.isEnabled=!v}
    private fun prepare(){
        if(busy||CaptureService.active)return
        val code=lang(); if(!Models.ready(Models.path(filesDir,code))){status.text="请先导入对应语音模型";return}
        if(!Settings.canDrawOverlays(this)){status.text="请先授权悬浮字幕";return}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),10);status.text="授权后再次开始";return}
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED && !getPreferences(0).getBoolean("asked",false)){getPreferences(0).edit().putBoolean("asked",true).apply();requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),11);return}
        setBusy(true);status.text="检查或下载本机翻译模型…";pendingBilingual=bilingual.isChecked
        val translator=Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(code).setTargetLanguage(TranslateLanguage.CHINESE).build())
        translator.downloadModelIfNeeded(DownloadConditions.Builder().requireWifi().build()).addOnCompleteListener { task ->
            translator.close(); if(isDestroyed||isFinishing)return@addOnCompleteListener
            setBusy(false)
            if(!task.isSuccessful){status.text="翻译模型未就绪，请连接 Wi-Fi 并检查模型服务";return@addOnCompleteListener}
            pendingLang=code
            status.text="模型就绪，请授权系统采集"
            startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(),12)
        }
    }
    @Deprecated("Activity result") override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        val code=pendingLang?:return;pendingLang=null
        if(resultCode!=RESULT_OK||data==null){status.text="已取消";return}
        if(requestCode==20){val uri=data.data?:return;setBusy(true);status.text="导入模型中…"
            Thread{ val result=runCatching{contentResolver.openInputStream(uri)!!.use{Models.install(filesDir,code,it)}};runOnUiThread{if(!isDestroyed){setBusy(false);status.text=if(result.isSuccess)"模型导入成功" else "导入失败：${result.exceptionOrNull()?.message}"}}}.start();return}
        if(requestCode==12){try{startForegroundService(Intent(this,CaptureService::class.java).apply{putExtra("result",resultCode);putExtra("grant",data);putExtra("lang",code);putExtra("bilingual",pendingBilingual)});status.text="正在启动，可切换视频 APP"}catch(e:Exception){status.text="启动失败：${e.message}"}}
    }
}
