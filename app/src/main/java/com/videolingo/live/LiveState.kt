package com.videolingo.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.*

object LiveState {
    @Volatile var capture="等待授权"
    @Volatile var speech="待机"
    @Volatile var translation="待机"
    @Volatile var volume=0
    @Volatile var paused=false
    @Volatile var lastDelay=0L
    private val bars=IntArray(64)
    fun reset(){
        capture="启动中";speech="加载中";translation="等待文字";volume=0;paused=false;lastDelay=0
        synchronized(bars){bars.fill(0)}
    }
    fun level(pcm:ShortArray){
        val peak=pcm.maxOfOrNull{abs(it.toInt())}?:0
        volume=if(peak==0)0 else (100+40*log10(peak/32768.0)).roundToInt().coerceIn(0,100)
        synchronized(bars){bars.copyInto(bars,0,1);bars[bars.lastIndex]=volume}
    }
    fun bars()=synchronized(bars){bars.copyOf()}
    fun summary()="采集   $capture\n识别   $speech\n翻译   $translation"
}
class WaveView(c:Context):View(c){
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(22,135,128);strokeCap=Paint.Cap.ROUND}
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        val a=LiveState.bars()
        val dx=width.toFloat()/a.size
        brush.strokeWidth=dx*0.58f
        val mid=height/2f
        for(i in a.indices){
            val bar=max(1f,(mid-dx)*a[i]/100f)
            canvas.drawLine(dx*(i+0.5f),mid-bar,dx*(i+0.5f),mid+bar,brush)
        }
    }
}

object Glossary {
    fun correct(source:String,translation:String,rules:String):String {
        var text=translation
        if(source.contains("箱根駅伝")){
            text=text.replace("箱根车站传","箱根驿传").replace("箱根站传","箱根驿传")
        }
        for(line in rules.lineSequence().take(100)){
            val p=line.split("=",limit=2).map{it.trim()}
            if(p.size==2 && p[0].isNotEmpty() && p[1].isNotEmpty() && p[1].length<=80 && text.length<2000)
                text=text.replace(p[0],p[1])
        }
        return text.take(2000)
    }
}
