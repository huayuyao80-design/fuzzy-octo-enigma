package com.videolingo.live

import android.app.*
import android.content.*
import android.media.projection.*
import android.os.*
import android.provider.Settings
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import java.io.File
import java.nio.*
import java.util.regex.Pattern
import org.junit.Assert.*
import org.junit.Test

class OfflineTest {
    private val ins=InstrumentationRegistry.getInstrumentation()
    private val c=ins.targetContext
    private val device=UiDevice.getInstance(ins)
    private fun airplane(){assertEquals(1,Settings.Global.getInt(c.contentResolver,Settings.Global.AIRPLANE_MODE_ON))}
    @Test fun offline(){
        airplane()
        val base=VoiceAssets.voice(c,false)
        base.writeText("truncated")
        VoiceAssets.prepareVoice(c,1){}
        assertTrue(SecureFiles.valid(base,VoiceAssets.BASE_SHA))
        VoiceAssets.prepareMT(c)
        val file=File(VoiceAssets.mtDir(c),"tokens.bin")
        file.writeText("invalid")
        VoiceAssets.prepareMT(c)
        assertTrue(SecureFiles.valid(file,VoiceAssets.manifest(c).getValue("tokens.bin")))
        val b=ins.context.assets.open("daily.pcm").use{it.readBytes()}
        val a=ShortArray(b.size/2)
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(a)
        WhisperEngine(base).use{engine->
            Japanese(VoiceAssets.mtDir(c)).use{mt->
                val start=SystemClock.elapsedRealtime()
                val r=engine.recognize(a,"auto")
                val asr=SystemClock.elapsedRealtime()
                assertEquals("ja",r.lang);assertTrue(r.text.isNotEmpty())
                val zh=mt.translate(r.text)
                Log.i("VLTEST","airplane=1 asrMs=${asr-start} mtMs=${SystemClock.elapsedRealtime()-asr} ${r.text} -> $zh")
                assertTrue(zh.any{it in '\u4e00'..'\u9fff'})
            }
        }
    }
    @Test fun liveAudio(){live(false)}
    @Test fun liveOcr(){live(true)}
    private fun live(ocr:Boolean){
        airplane()
        device.wakeUp()
        val prefs=c.getSharedPreferences("appearance",Context.MODE_PRIVATE)
        prefs.edit().putInt("mode",if(ocr)1 else 0).putInt("language",1).putInt("model",1).commit()
        val activity=ins.startActivitySync(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try{
            device.wait(Until.findObject(By.textContains("开始翻译")),8000)?.click()?:error("start button")
            // Interact only with the normal system consent dialog in the disposable test AVD.
            val select=device.wait(Until.findObject(By.res("com.android.systemui","screen_share_mode_spinner")),6000)
            if(select!=null){
                select.click()
                device.wait(Until.findObject(By.text(Pattern.compile("(?i).*entire screen.*"))),2500)?.click()
            }
            val yes=device.wait(Until.findObject(By.res("android","button1")),6000)
                ?:device.wait(Until.findObject(By.text(Pattern.compile("(?i)Start now|Start recording|Share screen|Share entire screen|Share|Start"))),2000)
            if(yes!=null)yes.click()
            for(n in 1..25){if(CaptureService.active)break;Thread.sleep(200)}
            check(CaptureService.active){"system consent incomplete · "+device.currentPackageName+" "+LiveState.summary()}
            device.executeShellCommand("am start -W -n org.videolingo.probe/.Playback")
            for(n in 1..120){if(LiveState.translation.contains("日中离线"))break;Thread.sleep(500)}
            val result=device.findObject(By.textContains("[日语]"))?.text
            Log.i("VLTEST","live ocr=$ocr "+LiveState.summary().replace("\n"," ")+" overlay="+result)
            assertTrue(LiveState.translation,LiveState.translation.contains("日中离线"))
            assertNotNull(result)
            device.setOrientationLeft();Thread.sleep(1600)
            assertTrue(CaptureService.active)
            val copy=device.wait(Until.findObject(By.text("复制")),4000)
            assertNotNull(copy)
            copy?.click()
            device.findObject(By.text("停止"))?.click()
            Thread.sleep(800);assertFalse(CaptureService.active)
        }finally{
            device.setOrientationNatural()
            c.stopService(Intent(c,CaptureService::class.java))
            ins.runOnMainSync{activity.finish()}
            device.executeShellCommand("am force-stop org.videolingo.probe")
        }
    }
}
