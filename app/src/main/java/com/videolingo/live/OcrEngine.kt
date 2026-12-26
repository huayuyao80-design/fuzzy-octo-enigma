package com.videolingo.live

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.nl.languageid.LanguageIdentification
import java.util.concurrent.TimeUnit

class OcrEngine(private val projection:MediaProjection, private val lang:String, private val density:Int,private val clock:()->Long,private val emit:(Utterance)->Unit,private val info:(String)->Unit) {
    private val worker=HandlerThread("caption-ocr").apply{start()}
    private val handler=Handler(worker.looper)
    private var reader:ImageReader?=null
    private var display:VirtualDisplay?=null
    @Volatile private var running=true
    private var lastScan=0L
    private var lastText=""
    private var lastSeen=0L
    private val recognizers=linkedMapOf<String,TextRecognizer>()
    private val lid=LanguageIdentification.getClient()
    private fun dims(w:Int,h:Int):Pair<Int,Int>{val scale=minOf(1.0,1280.0/maxOf(w,h));return maxOf(2,(w*scale).toInt()) to maxOf(2,(h*scale).toInt())}
    private fun createReader(w:Int,h:Int):ImageReader=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2).apply{setOnImageAvailableListener({r->scan(r)},handler)}
    fun start(w:Int,h:Int){
        val (a,b)=dims(w,h)
        val r=createReader(a,b);reader=r
        display=projection.createVirtualDisplay("VideoLingo OCR",a,b,density,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,r.surface,null,null)
        if(display==null)error("屏幕采集无法启动")
    }
    fun resize(w:Int,h:Int){
        if(w<=0||h<=0)return
        handler.post{if(!running)return@post;val d=display?:return@post;val (a,b)=dims(w,h);if(reader?.width==a&&reader?.height==b)return@post
            runCatching{val r=createReader(a,b);d.resize(a,b,density);d.surface=r.surface;reader?.close();reader=r}.onFailure{info("画面尺寸调整失败，请重新开始")}
        }
    }
    private fun client(code:String)=recognizers.getOrPut(code){when(code){
        "ja"->TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        "zh"->TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        "ko"->TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        else->TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }}
    private fun hasKana(s:String)=s.any{it in '\u3040'..'\u30ff'}
    private fun hasHangul(s:String)=s.any{it in '\uac00'..'\ud7af' || it in '\u1100'..'\u11ff'}
    private fun scan(r:ImageReader){
        val image=runCatching{r.acquireLatestImage()}.getOrNull()?:return
        val now=SystemClock.elapsedRealtime()
        if(!running||now-lastScan<1400){image.close();return}
        lastScan=now
        var full:Bitmap?=null;var crop:Bitmap?=null
        try {
            val w=image.width;val h=image.height;val plane=image.planes[0]
            val padded=plane.rowStride/plane.pixelStride
            full=Bitmap.createBitmap(padded,h,Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(plane.buffer)
            val y=(h*0.52).toInt()
            crop=Bitmap.createBitmap(full,0,y,w,h-y)
        } catch(e:Exception){info("画面读取失败")} finally{image.close()}
        try {
            val bitmap=crop?:return
            val input=InputImage.fromBitmap(bitmap,0)
            val choices=if(lang=="auto")listOf("ja","ko","en","zh")else listOf(lang)
            var chosenText="";var chosenLang="";var best=-1
            for(code in choices){
                if(!running)return
                val result=Tasks.await(client(code).process(input),10,TimeUnit.SECONDS)
                val raw=result.text.replace(Regex("\\s+")," ").trim().take(500)
                if(raw.length<2)continue
                val detected=if(hasKana(raw))"ja" else if(hasHangul(raw))"ko" else Tasks.await(lid.identifyLanguage(raw),5,TimeUnit.SECONDS)
                val use=if(lang=="auto")detected.substringBefore("-") else lang
                if(use !in listOf("en","ja","ko","zh") || (lang=="auto"&&code!=use))continue
                val score=raw.count{it.isLetterOrDigit()}
                if(score>best){best=score;chosenText=raw;chosenLang=use}
            }
            if(chosenText.isBlank()){
                if(now-lastSeen>5000){lastText="";info("未识别到支持的字幕")}
                return
            }
            lastSeen=now
            if(chosenText==lastText)return
            lastText=chosenText
            val end=clock()
            if(running)emit(Utterance((end-1400).coerceAtLeast(0),end,chosenText,chosenLang))
        }catch(e:Exception){if(running)info("OCR 识别暂时失败")}finally{if(crop!==full)crop?.recycle();full?.recycle()}
    }
    fun stop(){
        running=false
        runCatching{display?.release()};display=null
        handler.post{runCatching{reader?.close()};reader=null;recognizers.values.forEach{runCatching{it.close()}};runCatching{lid.close()};worker.quitSafely()}
    }
}
