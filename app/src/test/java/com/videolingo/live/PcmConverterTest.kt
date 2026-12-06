package com.videolingo.live
import org.junit.Assert.*
import org.junit.Test
class PcmConverterTest {
    @Test fun stereo48k(){val c=PcmConverter(48000,2);val input=ShortArray(96000){if(it%2==0)1000 else 3000};val a=c.convert(input,input.size);assertEquals(16000,a.size);assertTrue(a.all{it==2000.toShort()})}
    @Test fun mono44100(){val c=PcmConverter(44100,1);val a=c.convert(ShortArray(44100){123},44100);assertEquals(16000,a.size);assertTrue(a.all{it==123.toShort()})}
    @Test fun splitFrame(){val c=PcmConverter(16000,2);assertEquals(0,c.convert(shortArrayOf(100),1).size);assertArrayEquals(shortArrayOf(200),c.convert(shortArrayOf(300),1))}
    @Test fun monoPassthrough(){val c=PcmConverter(16000,1);val a=shortArrayOf(-32768,0,32767);assertArrayEquals(a,c.convert(a,a.size))}
}
