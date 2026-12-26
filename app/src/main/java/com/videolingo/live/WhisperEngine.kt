package com.videolingo.live

import java.io.File

class WhisperEngine(model:File):AutoCloseable {
    data class Result(val lang:String,val text:String)
    private var handle=run { System.loadLibrary("videolingo_whisper"); nativeOpen(model.absolutePath) }
    init { check(handle!=0L){"Whisper 无法加载模型"} }
    fun recognize(pcm:ShortArray,lang:String):Result {
        check(handle!=0L)
        val bytes=nativeRecognize(handle,pcm,lang)?:error("Whisper 推理失败")
        val value=String(bytes,Charsets.UTF_8)
        return Result(value.substringBefore('\n'),value.substringAfter('\n',"").trim())
    }
    override fun close(){if(handle!=0L){nativeClose(handle);handle=0}}
    private external fun nativeOpen(path:String):Long
    private external fun nativeRecognize(handle:Long,pcm:ShortArray,lang:String):ByteArray?
    private external fun nativeClose(handle:Long)
}
