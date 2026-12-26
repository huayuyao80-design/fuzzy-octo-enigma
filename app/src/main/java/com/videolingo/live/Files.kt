package com.videolingo.live

import java.io.*
import java.net.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale

object SecureFiles {
    fun hash(file:File):String {
        val md=MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use{f->
            val buf=ByteArray(131072)
            while(true){val n=f.read(buf);if(n<0)break;md.update(buf,0,n)}
        }
        return md.digest().joinToString(""){"%02x".format(Locale.ROOT,it.toInt() and 255)}
    }
    fun valid(f:File,sha:String)=f.isFile && hash(f)==sha
    private fun replace(f:File,out:File){
        Files.move(f.toPath(),out.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
    }
    fun install(input:InputStream,out:File,sha:String,limit:Long){
        val temp=File(out.parentFile,out.name+".tmp")
        try {
            temp.outputStream().buffered().use{dst->
                var total=0L
                val buf=ByteArray(131072)
                while(true){val n=input.read(buf);if(n<0)break;total+=n;require(total<=limit){"文件超限"};dst.write(buf,0,n)}
            }
            check(valid(temp,sha)){"文件校验失败，请检查版本和模型类型"}
            replace(temp,out)
        }finally{temp.delete()}
    }
    fun connect(address:String,start:Long=0):HttpURLConnection{
        var url=URL(address)
        repeat(8){
            require(url.protocol=="https" && url.userInfo==null)
            val c=url.openConnection() as HttpURLConnection
            c.connectTimeout=15000;c.readTimeout=45000;c.instanceFollowRedirects=false
            c.setRequestProperty("User-Agent","VideoLingo-Android/0.5")
            c.setRequestProperty("Accept-Encoding","identity")
            if(start>0)c.setRequestProperty("Range","bytes=$start-")
            try{
                if(c.responseCode !in listOf(301,302,303,307,308))return c
                url=URL(url,c.getHeaderField("Location")?:error("重定向失败"))
            }catch(e:Exception){c.disconnect();throw e}
            c.disconnect()
        }
        error("重定向过多")
    }
    @Synchronized fun download(url:String,out:File,sha:String,limit:Long,progress:(String)->Unit){
        require(sha.matches(Regex("[0-9a-f]{64}")))
        if(valid(out,sha))return
        val temp=File(out.parentFile,out.name+"-"+sha.take(12)+".part")
        if(temp.exists() && valid(temp,sha)){replace(temp,out);return}
        if(temp.length()>=limit)temp.delete()
        val start=temp.length()
        val c=connect(url,start)
        try{
            if(c.responseCode==416){temp.delete();error("远端文件已变更，请重试")}
            val resume=c.responseCode==206 && c.getHeaderField("Content-Range")?.startsWith("bytes $start-")==true
            check(c.responseCode==200 || resume){"下载失败 HTTP "+c.responseCode}
            var current=if(resume)start else 0L
            val total=if(c.contentLengthLong>0)current+c.contentLengthLong else -1L
            check(total<=limit)
            val buf=ByteArray(131072)
            var last=-1L
            c.inputStream.use{src->FileOutputStream(temp,resume).use{dst->
                while(true){
                    if(Thread.currentThread().isInterrupted)throw InterruptedException()
                    val n=src.read(buf);if(n<0)break;current+=n
                    require(current<=limit){"下载超过上限"};dst.write(buf,0,n)
                    if(current/1048576!=last){
                        last=current/1048576
                        progress("已下载 $last MiB"+if(total>0)" · ${current*100/total}%" else "")
                    }
                }
            }}
            if(total>0 && current!=total)error("网络中断，再次点击可续传")
            if(!valid(temp,sha)){temp.delete();error("下载文件损坏，未安装")}
            replace(temp,out)
        }finally{c.disconnect()}
    }
}
