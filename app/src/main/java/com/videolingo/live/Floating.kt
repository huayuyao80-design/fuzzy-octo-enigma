package com.videolingo.live

import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import kotlin.math.*

class Floating(private val c:Context, private val i:Intent,stop:()->Unit) {
    private val wm=c.getSystemService(WindowManager::class.java)
    private fun dp(n:Int)=(n*c.resources.displayMetrics.density).roundToInt()
    private val label=TextView(c)
    private val panel=LinearLayout(c)
    private val params=WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_SECURE,PixelFormat.TRANSLUCENT)
    private val screen=Point()
    private var old=""
    private var collapsed=false
    private val bar=LinearLayout(c)
    init{
        params.gravity=Gravity.TOP or Gravity.START
        val bg=when(i.getIntExtra("bg",0)){1->0x142946;2->0x104539;else->0}
        panel.orientation=LinearLayout.VERTICAL
        panel.background=GradientDrawable().apply{
            setColor((i.getIntExtra("opacity",80).coerceIn(30,100)*255/100 shl 24) or bg)
            cornerRadius=dp(13).toFloat()
        }
        label.apply{
            text="准备翻译…";textSize=i.getIntExtra("size",20).coerceIn(14,32).toFloat()
            gravity=Gravity.CENTER;setTextColor(listOf(Color.WHITE,Color.YELLOW,Color.CYAN)[i.getIntExtra("color",0).coerceIn(0,2)])
            setPadding(dp(10),dp(5),dp(10),dp(8));maxLines=6
        }
        fun key(title:String,fn:(TextView)->Unit):TextView{
            val b=TextView(c).apply{
                text=title;textSize=14f;setTextColor(Color.WHITE);gravity=Gravity.CENTER
                setPadding(dp(9),dp(8),dp(9),dp(8));setOnClickListener{fn(this)}
            }
            bar.addView(b);return b
        }
        val grip=key("⠿  移动"){}
        key("复制"){if(old.isNotBlank())c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("字幕",old))}
        key("收起"){b->collapsed=!collapsed;label.visibility=if(collapsed)View.GONE else View.VISIBLE;b.text=if(collapsed)"展开" else "收起";panel.post{adjust()}}
        key("停止"){stop()}
        bar.gravity=Gravity.CENTER
        panel.addView(bar,-1,-2);panel.addView(label,-1,-2)
        var x0=0f;var y0=0f;var x=0;var y=0
        val drag=View.OnTouchListener{v,e->
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{x0=e.rawX;y0=e.rawY;x=params.x;y=params.y}
                MotionEvent.ACTION_MOVE->{params.x=x+(e.rawX-x0).roundToInt();params.y=y+(e.rawY-y0).roundToInt();adjust()}
                MotionEvent.ACTION_UP->v.performClick()
            };true
        }
        grip.setOnTouchListener(drag);label.setOnTouchListener(drag)
        resize()
        wm.addView(panel,params)
        panel.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->adjust()}
    }
    @Suppress("DEPRECATION")
    fun resize(){
        wm.defaultDisplay.getRealSize(screen)
        params.width=min(dp(550),(screen.x*0.86).roundToInt())
        params.x=(screen.x-params.width)/2
        params.y=if(i.getIntExtra("position",0)==0)dp(54) else screen.y-dp(184)
        adjust()
    }
    private fun adjust(){
        params.x=params.x.coerceIn(0,max(0,screen.x-params.width))
        params.y=params.y.coerceIn(0,max(0,screen.y-panel.height-dp(28)))
        if(panel.isAttachedToWindow)wm.updateViewLayout(panel,params)
    }
    fun show(text:String){old=text;label.text=text}
    fun close(){if(panel.isAttachedToWindow)wm.removeView(panel)}
}
