package com.videolingo.live

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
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
    private lateinit var mode: Spinner
    private lateinit var modelLanguage: Spinner
    private lateinit var bilingual: CheckBox
    private lateinit var saveHistory: CheckBox
    private lateinit var status: TextView
    private lateinit var start: Button
    private lateinit var install: Button
    private lateinit var size: SeekBar
    private lateinit var opacity: SeekBar
    private lateinit var position: Spinner
    private lateinit var color: Spinner
    private var busy=false
    private var pendingModel:String?=null
    private var pending:Intent?=null
    private var exportText=""
    private val codes=listOf("auto","en","ja","ko")
    private val modelCodes=Models.ids.keys.toList()
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val page=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(36),dp(20),dp(24)); setBackgroundColor(Color.rgb(245,248,252)) }
        setContentView(ScrollView(this).apply{isFillViewport=true;addView(page)})
        val p=getSharedPreferences("appearance",MODE_PRIVATE)
        fun text(s:String,sz:Float=15f)=TextView(this).apply{text=s;textSize=sz;setTextColor(Color.rgb(23,40,62));setPadding(0,dp(8),0,dp(8));page.addView(this)}
        fun button(s:String,action:()->Unit)=Button(this).apply{text=s;setOnClickListener{action()};page.addView(this,ViewGroup.LayoutParams(-1,-2))}
        fun spinner(items:Array<String>,selected:Int=0)=Spinner(this).apply{adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,items);page.addView(this);setSelection(selected.coerceIn(0,items.size-1))}
        fun slider(maximum:Int,initial:Int)=SeekBar(this).apply{max=maximum;progress=initial.coerceIn(0,maximum);page.addView(this)}
        text("VideoLingo Live",29f);text("0.4 Whisper 多语言测试版")
        text("翻译模式")
        mode=spinner(arrayOf("声音翻译（Whisper）","画面 OCR 字幕翻译"))
        language=spinner(arrayOf("自动识别","英语 → 中文","日语 → 中文","韩语 → 中文"),0)
        text("内置 Whisper Base 多语言模型，自动识别英语、日语、韩语；其他识别出的语言暂不翻译。首次仍需下载 Google 文字翻译模型。声音每约6秒分段识别，速度取决于手机。")
        modelLanguage=spinner(arrayOf("Whisper Base 多语言（内置）"))
        install=button("检查内置模型"){ if(!busy&&!CaptureService.active){status.text=if(WhisperEngine.ready(filesDir))"Whisper 模型已安装" else "将在首次开始时从 APK 安装"} }
        text("悬浮字幕设置")
        bilingual=CheckBox(this).apply{text="显示原文和中文";isChecked=p.getBoolean("bilingual",true);page.addView(this)}
        saveHistory=CheckBox(this).apply{text="保存本次字幕历史（仅本机，最多500条）";isChecked=false;page.addView(this)}
        text("字体大小：14–32 sp");size=slider(18,p.getInt("size",20)-14)
        text("背景不透明度：30–100%");opacity=slider(70,p.getInt("opacity",80)-30)
        color=spinner(arrayOf("白色","黄色","青色"),p.getInt("color",0))
        position=spinner(arrayOf("屏幕上方（OCR 推荐）","屏幕下方（可能遮挡原字幕）"),p.getInt("position",0))
        button("授权悬浮字幕"){startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+packageName)))}
        start=button("准备模型并开始翻译"){prepare()}
        button("停止翻译"){stopService(Intent(this,CaptureService::class.java));status.text="已请求停止"}
        status=text("等待操作")
        button("查看声音诊断"){val d=getSharedPreferences("diagnostics",MODE_PRIVATE);val models="Whisper Base："+if(WhisperEngine.ready(filesDir))"已安装" else "尚未解压";AlertDialog.Builder(this).setTitle("声音诊断").setMessage(models+"\n"+d.getString("last","尚未采集")+"\n"+d.getString("translation","尚无翻译结果")).setPositiveButton("关闭",null).show()}
        button("查看字幕历史"){val rows=History.read(this);AlertDialog.Builder(this).setTitle("本机最近一次保存的字幕").setMessage(if(rows.isEmpty())"暂无记录" else rows.takeLast(80).joinToString("\n\n"){CaptionLogic.stamp(it.start)+"  "+it.lang+"\n"+it.source+"\n"+it.translated}).setPositiveButton("关闭",null).show()}
        button("导出 SRT"){val rows=History.read(this);if(rows.isEmpty()){status.text="没有可导出的字幕";return@button};exportText=CaptionLogic.srt(rows,bilingual.isChecked);startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{type="application/x-subrip";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,"VideoLingo-session.srt")},30)}
        button("清除历史"){if(CaptureService.active){status.text="请先停止翻译";return@button};AlertDialog.Builder(this).setMessage("删除本机保存的字幕？").setPositiveButton("删除"){_,_->History.clear(this);status.text="已清除"}.setNegativeButton("取消",null).show()}
        text("隐私：只采集你授权且系统允许的声音或屏幕，不保存原始声音或截图，不主动上传内容。OCR 可能识别底部其他文字；请选择目标 APP（系统支持时），避免显示私密内容。SRT 时间从本次采集开始计算，不是视频原时间轴。设置在下次开始生效。")
    }
    private fun setBusy(v:Boolean){busy=v;start.isEnabled=!v;install.isEnabled=!v;language.isEnabled=!v;mode.isEnabled=!v;modelLanguage.isEnabled=!v}
    private fun prepare(){
        if(busy||CaptureService.active)return
        val code=codes[language.selectedItemPosition];val ocr=mode.selectedItemPosition==1
        val required=if(code=="auto")modelCodes else listOf(code)
        
        if(!Settings.canDrawOverlays(this)){status.text="请先授权悬浮字幕";return}
        if(!ocr && checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),10);status.text="授权后再次开始";return}
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED && !getPreferences(0).getBoolean("asked",false)){getPreferences(0).edit().putBoolean("asked",true).apply();requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),11);return}
        val font=size.progress+14;val alpha=opacity.progress+30;val pos=position.selectedItemPosition;val col=color.selectedItemPosition
        getSharedPreferences("appearance",MODE_PRIVATE).edit().putBoolean("bilingual",bilingual.isChecked).putInt("size",font).putInt("opacity",alpha).putInt("position",pos).putInt("color",col).apply()
        val config=Intent(this,CaptureService::class.java).apply{putExtra("lang",code);putExtra("ocr",ocr);putExtra("bilingual",bilingual.isChecked);putExtra("history",saveHistory.isChecked);putExtra("size",font);putExtra("opacity",alpha);putExtra("position",pos);putExtra("color",col)}
        setBusy(true)
        fun next(index:Int){
            if(isDestroyed||isFinishing)return
            if(index>=required.size){pending=config;setBusy(false);status.text="模型就绪，请授权系统采集";startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(),12);return}
            val l=required[index];status.text="检查翻译模型 "+l+"…"
            val t=Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(l).setTargetLanguage(TranslateLanguage.CHINESE).build())
            t.downloadModelIfNeeded(DownloadConditions.Builder().build()).addOnCompleteListener{task->t.close();if(isDestroyed||isFinishing)return@addOnCompleteListener;if(task.isSuccessful)next(index+1)else{setBusy(false);status.text="文字翻译模型 "+l+" 下载失败："+(task.exception?.message?:task.exception?.javaClass?.simpleName?:"未知错误")+"。语音模型无需重新下载。请检查网络或 Google 模型服务。"}}
        }
        if(ocr){next(0);return}
        if(WhisperEngine.ready(filesDir)){next(0);return}
        status.text="正在安装内置 Whisper 模型（无需联网）"
        Thread {
            val result=runCatching{WhisperEngine.install(this)}
            runOnUiThread{
                if(isDestroyed||isFinishing)return@runOnUiThread
                if(result.isSuccess)next(0)
                else{setBusy(false);status.text="Whisper 模型安装失败："+result.exceptionOrNull()?.message}
            }
        }.start()
    }

    @Deprecated("Activity result") override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(resultCode!=RESULT_OK||data==null){pending=null;pendingModel=null;exportText="";status.text="已取消";return}
        if(requestCode==30){val uri=data.data?:return;val result=runCatching{contentResolver.openOutputStream(uri)?.use{it.write(exportText.toByteArray(Charsets.UTF_8))}?:error("无法写入")};exportText="";status.text=if(result.isSuccess)"已导出 SRT" else "导出失败";return}
        if(requestCode==20){val code=pendingModel?:return;pendingModel=null;val uri=data.data?:return;setBusy(true);status.text="导入模型中…";Thread{val result=runCatching{contentResolver.openInputStream(uri)!!.use{Models.install(filesDir,code,it)}};runOnUiThread{if(!isDestroyed){setBusy(false);status.text=if(result.isSuccess)"模型导入成功" else "导入失败："+result.exceptionOrNull()?.message}}}.start();return}
        if(requestCode==12){val i=pending?:return;pending=null;try{startForegroundService(i.putExtra("result",resultCode).putExtra("grant",data));status.text="正在启动，可切换视频 APP"}catch(e:Exception){status.text="启动失败："+e.message}}
    }
}
