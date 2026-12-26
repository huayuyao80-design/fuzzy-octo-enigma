package com.videolingo.live

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import com.google.mlkit.nl.translate.*
import com.google.mlkit.common.model.DownloadConditions
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@Suppress("DEPRECATION")
class MainActivity:Activity(){
    private val codes=listOf("auto","ja","en","ko","zh")
    private val p by lazy {getSharedPreferences("appearance",MODE_PRIVATE)}
    private val main=Handler(Looper.getMainLooper())
    private val ink=Color.rgb(21,40,59)
    private val teal=Color.rgb(3,108,102)
    private lateinit var page:LinearLayout
    private lateinit var language:Spinner
    private lateinit var mode:Spinner
    private lateinit var model:Spinner
    private lateinit var extended:CheckBox
    private lateinit var bilingual:CheckBox
    private lateinit var save:CheckBox
    private lateinit var start:Button
    private lateinit var status:TextView
    private lateinit var monitor:TextView
    private lateinit var wave:WaveView
    private lateinit var size:SeekBar
    private lateinit var opacity:SeekBar
    private lateinit var position:Spinner
    private lateinit var color:Spinner
    private lateinit var bg:Spinner
    private var busy=false
    private var pending:Intent?=null
    private var modelImport=0
    private var exportText=""
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun message(s:String){status.text=s}
    private fun notice(s:String){message(s);Toast.makeText(this,s,Toast.LENGTH_SHORT).show()}
    private fun rounded(fill:Int)=GradientDrawable().apply{setColor(fill);cornerRadius=dp(12).toFloat()}
    private fun label(s:String,sz:Int=15,bold:Boolean=false)=TextView(this).apply{
        text=s;textSize=sz.toFloat();setTextColor(if(bold)ink else Color.rgb(66,86,102))
        if(bold)setTypeface(Typeface.DEFAULT,Typeface.BOLD)
        setPadding(0,dp(if(bold)16 else 6),0,dp(6));page.addView(this,-1,-2)
    }
    private fun button(title:String,primary:Boolean=false,run:()->Unit)=Button(this).apply{
        text=title;isAllCaps=false;textSize=16f;setTextColor(if(primary)Color.WHITE else teal)
        background=rounded(if(primary)teal else Color.WHITE)
        setOnClickListener{run()}
        page.addView(this,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(7)})
    }
    private fun spinner(a:Array<String>,key:String)=Spinner(this).apply{
        adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,a)
        setSelection(p.getInt(key,0).coerceIn(a.indices));page.addView(this,-1,dp(50))
    }
    private fun toggle(s:String,value:Boolean)=CheckBox(this).apply{text=s;isChecked=value;page.addView(this,-1,dp(44))}
    private fun slider(m:Int,n:Int)=SeekBar(this).apply{max=m;progress=n.coerceIn(0,m);page.addView(this,-1,dp(40))}
    private val tick=object:Runnable{
        override fun run(){
            monitor.text=if(CaptureService.active)LiveState.summary() else getSharedPreferences("diagnostics",MODE_PRIVATE).getString("last","采集   等待授权\n识别   待机\n翻译   待机")
            wave.invalidate()
            start.isEnabled=!busy && pending==null && !CaptureService.active
            main.postDelayed(this,250)
        }
    }
    override fun onResume(){super.onResume();main.removeCallbacks(tick);main.post(tick)}
    override fun onPause(){main.removeCallbacks(tick);super.onPause()}
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        page=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(36),dp(20),dp(56));setBackgroundColor(Color.rgb(241,247,248))
        }
        val scroll=ScrollView(this).apply{isFillViewport=true;addView(page)}
        setContentView(scroll)
        scroll.setOnApplyWindowInsetsListener{_,ins->
            page.setPadding(dp(20)+ins.systemWindowInsetLeft,dp(14)+ins.systemWindowInsetTop,dp(20)+ins.systemWindowInsetRight,dp(26)+ins.systemWindowInsetBottom);ins
        }
        label("VideoLingo   /   LIVE     0.5",23,true)
        label("日语转中文 · 内置语音识别和翻译模型",14)
        mode=spinner(arrayOf("内录视频声音","识别画面字幕 · OCR"),"mode")
        language=spinner(arrayOf("自动识别 → 中文","日语 → 中文","英语 → 中文","韩语 → 中文","中文 · 直接显示"),"language")
        button("①  授权悬浮字幕"){
            runCatching{startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))}.onFailure{notice("请在系统设置中允许显示在其他应用上层")}
        }
        start=button("②  开始翻译",true){prepare()}
        button("停止翻译"){pending=null;stopService(Intent(this,CaptureService::class.java));message("已请求停止采集")}
        status=label("首次使用建议锁定日语。英语和韩语请先准备翻译包。",14)
        status.setTextColor(teal)
        wave=WaveView(this);page.addView(wave,-1,dp(45))
        monitor=label("等待启动",14)
        monitor.apply{background=rounded(Color.WHITE);setPadding(dp(12),dp(14),dp(12),dp(14));setLineSpacing(dp(5).toFloat(),1f)}
        label("声音与离线模型",19,true)
        model=spinner(arrayOf("自动 · 按内存、温度和耗时选择","Whisper Base · 内置","Whisper Small · 选装"),"model")
        extended=toggle("长句模式 · 最长 8.8 秒，适合新闻",p.getBoolean("extended",false))
        label("通常按停顿分句，默认最长 6.8 秒。锁定日语时优先加速短句。")
        label("自动模式优先保障流畅。长时间静音可能是应用限制内录，可停止后选 OCR。",14)
        button("校验并修复内置模型"){backgroundTask{
            VoiceAssets.prepareVoice(this,1){progress(it)}
            VoiceAssets.prepareMT(this)
            "内置 Base 和日中翻译包已校验"
        }}
        button("离线自测 · 日语翻译成中文"){backgroundTask{
            VoiceAssets.prepareMT(this)
            val result=Japanese(VoiceAssets.mtDir(this)).use{it.translate("この電車は東京駅に止まりますか。")}
            ui{dialog("日中本地翻译","この電車は東京駅に止まりますか。\n\n$result")}
            "离线翻译已运行"
        }}
        button("下载或续传 Small · 约 190 MB"){backgroundTask{
            SecureFiles.download(VoiceAssets.SMALL_URL,VoiceAssets.voice(this,true),VoiceAssets.SMALL_SHA,VoiceAssets.LIMIT){progress(it)}
            "Small 校验通过，可在模型设置中选择"
        }}
        button("导入本地模型文件"){
            AlertDialog.Builder(this).setTitle("仅接收校验匹配的模型").setItems(arrayOf(VoiceAssets.BASE,VoiceAssets.SMALL,VoiceAssets.MT)){_,i->
                modelImport=i;pick(20)
            }.show()
        }
        button("准备英语、韩语或日语备用翻译包"){languagePacks()}
        button("字幕术语纠正"){terms()}
        label("悬浮字幕",19,true)
        bilingual=toggle("显示原文和中文",p.getBoolean("bilingual",true))
        save=toggle("在本机保存字幕历史（最近 500 条）",false)
        label("字体大小  14–32 sp");size=slider(18,p.getInt("size",20)-14)
        label("背景不透明度  30–100%");opacity=slider(70,p.getInt("opacity",80)-30)
        color=spinner(arrayOf("白色文字","黄色文字","青色文字"),"color")
        bg=spinner(arrayOf("黑色背景","深蓝背景","墨绿背景"),"bg")
        position=spinner(arrayOf("屏幕上方 · OCR 推荐","屏幕下方"),"position")
        label("拖动字幕或移动按钮调整位置。修改设置后重新开始即可生效。")
        button("查看与复制字幕历史"){history()}
        button("导出 SRT"){exportSrt()}
        button("导入旧版 SRT"){pick(31)}
        button("清除本机历史"){
            if(CaptureService.active){notice("请先停止翻译");return@button}
            AlertDialog.Builder(this).setMessage("删除本机保存的字幕？").setPositiveButton("删除"){_,_->History.clear(this);notice("已清除")}.setNegativeButton("取消",null).show()
        }
        label("版本与隐私",19,true)
        button("检查更新 · GitHub Releases"){Updater(this){notice(it)}.checkUpdates()}
        button("模型与开源说明"){
            val licenses=runCatching{listOf("NOTICE.txt","LICENSE.txt").joinToString("\n"){File(VoiceAssets.mtDir(this),it).readText()}}.getOrDefault("请先校验内置模型以查看完整授权文本。")
            dialog("模型与开源说明","Whisper.cpp · MIT\n"+assets.open("voice/WHISPER-LICENSE.txt").bufferedReader().use{it.readText()}+"\nONNX Runtime · MIT\nMarian JA-ZH · NowSub / shun89\n"+licenses)
        }
        label("仅在授权期间采集系统允许的音频或画面。原始声音和截图不会保存或上传。字幕历史仅在勾选时保存在本机。SRT 使用采集相对时间，多次保存会接续上次时间轴。仅在需要时联网下载模型或检查更新。",13)
    }
    private fun ui(action:()->Unit)=runOnUiThread{if(!isDestroyed&&!isFinishing)action()}
    private fun progress(s:String){ui{message(s)}}
    private fun dialog(title:String,text:String){AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("关闭",null).show()}
    private fun backgroundTask(f:()->String){
        if(busy||pending!=null||CaptureService.active){notice("请先结束当前操作");return}
        busy=true;message("正在处理…")
        Thread{
            val result=runCatching{f()}
            ui{busy=false;notice(result.getOrElse{"操作失败 · "+(it.message?:it.javaClass.simpleName)})}
        }.start()
    }
    private fun languagePacks(){
        val choices=arrayOf("英语","韩语","日语备用","全部 · 各自下载")
        AlertDialog.Builder(this).setTitle("Google 本地翻译模型").setItems(choices){_,i->
            val langs=listOf("en","ko","ja")
            val codes=if(i==3)langs else listOf(langs[i])
            val results=mutableListOf<String>()
            for(code in codes){
                val t=Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(code).setTargetLanguage("zh").build())
                t.downloadModelIfNeeded(DownloadConditions.Builder().build()).addOnCompleteListener{task->
                    t.close()
                    results+=choices[langs.indexOf(code)]+if(task.isSuccessful)" 已就绪" else " 失败 · "+task.exception?.message
                    if(results.size==codes.size)ui{dialog("各语言包独立使用",results.joinToString("\n"))}
                }
            }
            notice("已开始检查选中的语言包，可继续使用其他语言")
        }.show()
    }
    private fun terms(){
        val edit=EditText(this).apply{hint="每行一条，例如\n青山学院大雪=青山学院大学";setText(p.getString("terms",""));minLines=4}
        AlertDialog.Builder(this).setTitle("纠正日中译文 · 误译=正确用词").setView(edit)
            .setPositiveButton("保存"){_,_->p.edit().putString("terms",edit.text.toString().take(5000)).apply()}.setNegativeButton("取消",null).show()
    }
    private fun history(){
        val rows=History.read(this)
        if(rows.isEmpty()){notice("暂未保存字幕");return}
        val text=rows.joinToString("\n\n"){CaptionLogic.stamp(it.start)+"  "+it.lang+"\n"+it.source+"\n"+it.translated}
        AlertDialog.Builder(this).setTitle("本机字幕 · ${rows.size} 条").setMessage(text).setPositiveButton("复制全部"){_,_->
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("字幕历史",text))
        }.setNegativeButton("关闭",null).show()
    }
    private fun pick(id:Int){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="*/*";addCategory(Intent.CATEGORY_OPENABLE)},id)}
    private fun exportSrt(){
        val rows=History.read(this)
        if(rows.isEmpty()){notice("暂无可导出的字幕");return}
        exportText=CaptionLogic.srt(rows,bilingual.isChecked)
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{type="application/x-subrip";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,"VideoLingo-session.srt")},30)
    }
    private fun prepare(){
        if(busy||pending!=null||CaptureService.active)return
        val ocr=mode.selectedItemPosition==1
        val code=codes[language.selectedItemPosition]
        if(!Settings.canDrawOverlays(this)){notice("请先授权悬浮字幕");return}
        if(!ocr && checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),10);return}
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED && !p.getBoolean("asked",false)){
            p.edit().putBoolean("asked",true).apply();requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),11);return
        }
        val tier=model.selectedItemPosition
        val prefs=mapOf("size" to size.progress+14,"opacity" to opacity.progress+30,"position" to position.selectedItemPosition,"color" to color.selectedItemPosition,"bg" to bg.selectedItemPosition,"language" to language.selectedItemPosition,"mode" to mode.selectedItemPosition,"model" to tier)
        val editor=p.edit().putBoolean("bilingual",bilingual.isChecked).putBoolean("extended",extended.isChecked)
        val config=Intent(this,CaptureService::class.java).apply{putExtra("lang",code);putExtra("ocr",ocr);putExtra("bilingual",bilingual.isChecked);putExtra("history",save.isChecked);putExtra("autoTier",tier==0);putExtra("extended",extended.isChecked)}
        for((k,v) in prefs){editor.putInt(k,v);config.putExtra(k,v)}
        editor.apply()
        busy=true;message("检查模型完整性…")
        Thread{
            val result=runCatching{
                if(!ocr)config.putExtra("small",VoiceAssets.prepareVoice(this,tier){progress(it)})
                if(code=="ja" || code=="auto"){
                    val mt=runCatching{VoiceAssets.prepareMT(this)}
                    if(mt.isFailure)ui{notice("内置翻译包不可用，将尝试备用翻译包 · "+mt.exceptionOrNull()?.message)}
                    config.putExtra("mtReady",mt.isSuccess)
                }
            }
            ui{
                busy=false
                if(result.isFailure){notice("语音模型准备失败 · "+result.exceptionOrNull()?.message);return@ui}
                pending=config
                message("允许采集后，切换至视频应用播放视频")
                runCatching{startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(),12)}.onFailure{pending=null;notice("未能打开系统采集授权")}
            }
        }.start()
    }
    override fun onRequestPermissionsResult(code:Int,perms:Array<out String>,grants:IntArray){
        super.onRequestPermissionsResult(code,perms,grants)
        if(code==11 || (code==10 && grants.firstOrNull()==PackageManager.PERMISSION_GRANTED))prepare()
        else notice("声音内录需录音权限，也可切换 OCR")
    }
    override fun onActivityResult(code:Int,result:Int,data:Intent?){
        super.onActivityResult(code,result,data)
        val config=if(code==12)pending.also{pending=null}else null
        if(result!=RESULT_OK || data==null){message("已取消");return}
        when(code){
            12->if(config!=null){
                runCatching{startForegroundService(config.putExtra("result",result).putExtra("grant",data));message("可切换至视频应用")}
                    .onFailure{notice("启动失败 · "+it.message)}
            }
            20->backgroundTask{contentResolver.openInputStream(data.data!!)!!.use{VoiceAssets.import(this,modelImport,it)};"已导入并验证"}
            30->{
                val saved=runCatching{check(exportText.isNotEmpty());contentResolver.openOutputStream(data.data!!)?.use{it.write(exportText.toByteArray())}?:error("无法写入")}
                exportText="";notice(if(saved.isSuccess)"已导出 SRT" else "导出失败")
            }
            31->backgroundTask{
                val s=contentResolver.openInputStream(data.data!!)!!.bufferedReader().use{r->
                    val b=CharArray(2_000_001);var used=0
                    while(used<b.size){val n=r.read(b,used,b.size-used);if(n<0)break;used+=n}
                    String(b,0,used)
                }
                val items=SrtImport.parse(s)
                require(items.isNotEmpty()){"未识别出 SRT 字幕"}
                require(History.read(this).size+items.size<=500){"导入将覆盖已有历史，请先导出备份并整理历史"}
                History.append(this,items);"已导入 ${items.size} 条字幕"
            }
        }
    }
}
