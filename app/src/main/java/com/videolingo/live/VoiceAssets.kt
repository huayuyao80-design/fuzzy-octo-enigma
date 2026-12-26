package com.videolingo.live

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import java.io.*
import java.util.zip.ZipInputStream

object VoiceAssets {
    const val BASE="ggml-base-q5_1.bin"
    const val SMALL="ggml-small-q5_1.bin"
    const val BASE_SHA="422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898"
    const val SMALL_SHA="ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb"
    const val SMALL_URL="https://huggingface.co/ggerganov/whisper.cpp/resolve/c521a4b02f422512d734391fdf08bb08c0862f68/ggml-small-q5_1.bin"
    const val MT="ja-zh.zip"
    const val LIMIT=210_000_000L
    fun mtDir(c:Context)=File(c.filesDir,"marian-ja-zh")
    fun voice(c:Context,small:Boolean)=File(c.filesDir,if(small)SMALL else BASE)
    fun manifest(c:Context)=c.assets.open("voice/models.sha256").bufferedReader().useLines{lines->
        lines.filter{it.isNotBlank()}.associate{row->
            val a=row.trim().split(Regex("\\s+"))
            require(a.size==2 && a[1].matches(Regex("[a-zA-Z0-9_.-]+")) && !a[1].startsWith("."))
            a[1] to a[0]
        }
    }
    @Synchronized fun prepareVoice(c:Context,choice:Int,report:(String)->Unit):Boolean{
        val base=voice(c,false)
        if(!SecureFiles.valid(base,BASE_SHA)){
            report("从安装包恢复 Whisper Base…")
            c.assets.open("voice/$BASE").use{SecureFiles.install(it,base,BASE_SHA,LIMIT)}
        }
        if(choice==1)return false
        val small=voice(c,true)
        if(!small.isFile){if(choice==2)report("Small 尚未安装，使用 Base");return false}
        val pm=c.getSystemService(PowerManager::class.java)
        val am=c.getSystemService(ActivityManager::class.java)
        val info=ActivityManager.MemoryInfo().also{am.getMemoryInfo(it)}
        val capable=info.availMem>2300_000_000L && info.totalMem>=6500_000_000L && !am.isLowRamDevice &&
            Runtime.getRuntime().availableProcessors()>=6 && !pm.isPowerSaveMode &&
            pm.currentThermalStatus<PowerManager.THERMAL_STATUS_MODERATE &&
            c.getSharedPreferences("diagnostics",Context.MODE_PRIVATE).getLong("smallTime",0)<3000
        if(choice==0 && !capable)return false
        if(SecureFiles.valid(small,SMALL_SHA))return true
        report("Small 校验失败，自动回退 Base，请重新下载 Small")
        return false
    }
    @Synchronized fun prepareMT(c:Context,force:Boolean=false){
        val entries=manifest(c)-MT
        val dir=mtDir(c)
        if(!force && entries.all{SecureFiles.valid(File(dir,it.key),it.value)})return
        c.assets.open("voice/$MT").use{unpack(c,it,entries)}
    }
    private fun unpack(c:Context,input:InputStream,entries:Map<String,String>){
        val dir=mtDir(c);check(dir.isDirectory||dir.mkdirs())
        val seen=mutableSetOf<String>()
        ZipInputStream(input.buffered()).use{zip->
            while(true){
                val name=zip.nextEntry?.name?:break
                require(name in entries && seen.add(name)){"无效语言包"}
                SecureFiles.install(zip,File(dir,name),entries.getValue(name),110_000_000L)
            }
        }
        check(seen==entries.keys){"语言包不完整"}
    }
    @Synchronized fun import(c:Context,kind:Int,input:InputStream){
        if(kind==2){
            val f=File(c.cacheDir,"import.zip")
            try{
                val entries=manifest(c)
                SecureFiles.install(input,f,entries.getValue(MT),LIMIT)
                f.inputStream().use{unpack(c,it,entries-MT)}
            }finally{f.delete()}
        }else SecureFiles.install(input,voice(c,kind==1),if(kind==1)SMALL_SHA else BASE_SHA,LIMIT)
    }
}
