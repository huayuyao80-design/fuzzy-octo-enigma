package com.videolingo.live

import android.content.Context
import java.io.File

class WhisperEngine(model:File):AutoCloseable {
    data class Result(val lang:String,val text:String)
    private var handle=nativeOpen(model.absolutePath)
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
    companion object {
        init { System.loadLibrary("videolingo_whisper") }
        private const val FILE="ggml-base-q5_1.bin"
        private const val SHA="a3733eda680ef76256db5fc5dd9de8629e62c5e7"
        fun path(root:File)=File(root,FILE)
        fun ready(root:File)=path(root).isFile&&path(root).length()>50_000_000
        @Synchronized fun install(c:Context){
            if(ready(c.filesDir))return
            val temp=File(c.filesDir,FILE+".tmp")
            try {
                val sha=java.security.MessageDigest.getInstance("SHA-1")
                c.assets.open("voice/"+FILE).use{input->temp.outputStream().use{output->
                    val buf=ByteArray(65536)
                    while(true){val n=input.read(buf);if(n<0)break;sha.update(buf,0,n);output.write(buf,0,n)}
                }}
                check(sha.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==SHA){"模型摘要不匹配"}
                val dest=path(c.filesDir);if(dest.exists())check(dest.delete());check(temp.renameTo(dest))
            }finally{temp.delete()}
        }
    }
}
