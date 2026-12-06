package com.videolingo.live
import org.junit.Assert.*
import org.junit.Test
class CaptionLogicTest {
    @Test fun timestamps(){assertEquals("01:02:03,004",CaptionLogic.stamp(3723004));assertEquals("00:00:00,000",CaptionLogic.stamp(-5))}
    @Test fun bilingual(){val s=CaptionLogic.srt(listOf(Caption(100,1500,"hello","你好","en")),true);assertEquals("1\n00:00:00,100 --> 00:00:01,500\nhello\n你好\n\n",s)}
    @Test fun sortingAndOverlap(){val s=CaptionLogic.srt(listOf(Caption(500,700,"b","乙","en"),Caption(0,600,"a","甲","en")),false);assertTrue(s.contains("00:00:00,600 --> 00:00:00,700"));assertFalse(s.contains("\na\n"))}
    @Test fun uncertainty(){assertNull(CaptionLogic.choose(listOf(Guess("en","a",.7,1),Guess("ja","b",.69,1))));assertNull(CaptionLogic.choose(listOf(Guess("en","a",.2,1))));assertNull(CaptionLogic.choose(emptyList()))}
    @Test fun candidate(){assertEquals("ja",CaptionLogic.choose(listOf(Guess("en","a",.55,1),Guess("ja","b",.9,2)))?.lang)}
}
