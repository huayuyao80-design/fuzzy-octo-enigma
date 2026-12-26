package com.videolingo.live

import org.junit.Test
import org.junit.Assert.*
import java.io.File

class UpgradeTest {
    @Test fun utterances(){
        val out=mutableListOf<SpeechFrames.Segment>()
        val vad=SpeechFrames{out.add(it)}
        vad.feed(ShortArray(32000));assertTrue(out.isEmpty())
        vad.feed(ShortArray(16000){if(it%80<40)1200 else -1200})
        vad.feed(ShortArray(8000));assertEquals(1,out.size)
        assertTrue(out.first().startMs in 1700..2100)
        vad.feed(ShortArray(128000){if(it%80<40)1200 else -1200})
        vad.finish()
        assertEquals(3,out.size)
        assertEquals(400L,out[1].endMs-out[2].startMs)
    }
    @Test fun dedup(){
        val c=SpeechFrames.Cleaner()
        assertEquals("",c.clean("（音楽）",0,100))
        assertEquals("東京駅まで",c.clean("東京駅まで",100,1000))
        assertEquals("行こう",c.clean("駅まで行こう",600,1500))
        assertEquals("行こう",c.clean("行こう",1700,2000))
    }
    @Test fun migrate(){
        val a=Caption(123,456,"ありがとう","谢谢","ja")
        val r=SrtImport.parse(CaptionLogic.srt(listOf(a),true))
        assertEquals(a,r.single().copy(lang="ja"))
        assertTrue(SrtImport.parse("not subtitles").isEmpty())
    }
    @Test fun invalidReplacementPreservesData(){
        val f=File.createTempFile("voice",".bin")
        try{
            f.writeText("working")
            assertThrows(IllegalStateException::class.java){SecureFiles.install("corrupt".byteInputStream(),f,"0".repeat(64),80)}
            assertEquals("working",f.readText())
        }finally{f.delete()}
    }
    @Test fun versions(){
        assertTrue(Versions.parse("v0.10")!!>Versions.parse("0.5")!!)
        assertNull(Versions.parse("v0.6/../x"))
    }
    @Test fun language(){
        assertEquals("ja",Detected.resolve("auto","zh","東京に行きます"))
        assertEquals("ko",Detected.resolve("auto","ja","안녕하세요"))
        assertEquals("zh",Detected.resolve("auto","en","今天星期一"))
        assertEquals("en",Detected.resolve("en","ja","東京に行きます"))
        assertEquals("ja",Detected.resolve("auto","ja","東京都庁"))
    }
    @Test fun glossary(){
        assertEquals("箱根驿传",Glossary.correct("箱根駅伝","箱根车站传",""))
        assertEquals("青山学院大学",Glossary.correct("","青山大","青山大=青山学院大学"))
    }
}
