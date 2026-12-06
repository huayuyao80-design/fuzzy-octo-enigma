package com.videolingo.live

// Stateful averaging downsampler: converts interleaved PCM16 to 16kHz mono.
class PcmConverter(private val rate:Int,private val channels:Int) {
    init { require(rate>=16000 && channels in 1..2) }
    private var phase=0
    private var sum=0L
    private var count=0
    private var channel=0
    private var frame=0
    fun convert(input:ShortArray,length:Int):ShortArray {
        require(length in 0..input.size)
        val out=ShortArray(length+1)
        var used=0
        for(i in 0 until length){
            frame+=input[i].toInt()
            channel++
            if(channel<channels)continue
            sum+=frame/channels;count++;frame=0;channel=0
            phase+=16000
            if(phase>=rate){out[used++]=(sum/count).toShort();phase-=rate;sum=0;count=0}
        }
        return out.copyOf(used)
    }
}
