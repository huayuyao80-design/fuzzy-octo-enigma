package com.videolingo.live

import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

object Models {
    val ids = linkedMapOf("en" to "vosk-model-small-en-us-0.15", "ja" to "vosk-model-small-ja-0.22", "ko" to "vosk-model-small-ko-0.22")
    fun path(root: File, lang: String) = File(root, ids.getValue(lang))
    fun ready(dir: File) = listOf("am/final.mdl", "conf/model.conf", "conf/mfcc.conf", "graph/words.txt").all { File(dir,it).let { f -> f.isFile && f.length()>0 } } || (listOf("am/final.mdl", "conf/model.conf", "conf/mfcc.conf", "graph/HCLr.fst", "graph/Gr.fst").all { File(dir,it).let { f -> f.isFile && f.length()>0 } })
    // Only the selected official model root is accepted. No archive paths escape staging.
    @Synchronized fun install(root: File, lang: String, input: InputStream) {
        val id=ids.getValue(lang); root.mkdirs(); val dest=path(root,lang)
        if(ready(dest)) return
        val stage=File(root,".staging-$id"); stage.deleteRecursively(); check(stage.mkdirs())
        try {
            var total=0L; var count=0
            val seen=HashSet<String>()
            ZipInputStream(input.buffered()).use { zip ->
                val buffer=ByteArray(32768)
                while(true) {
                    val e=zip.nextEntry ?: break
                    require(++count<=4096) { "文件数量超限" }
                    val name=e.name.trimEnd('/')
                    require(name==id || name.startsWith("$id/")) { "请选择对应语言的官方模型 ZIP" }
                    val relative=name.removePrefix(id).trimStart('/')
                    require(!relative.contains('\\') && relative.split('/').none{it==".." || it=="." || it.contains(':')}) { "非法路径" }
                    val out=File(stage,relative)
                    require(out.canonicalPath==stage.canonicalPath || out.canonicalPath.startsWith(stage.canonicalPath+File.separator))
                    require(seen.add(name)) { "重复文件" }
                    if(e.isDirectory) { check(out.isDirectory || out.mkdirs()) } else {
                        require(relative.isNotEmpty()); out.parentFile?.mkdirs()
                        out.outputStream().use { os -> while(true) { val n=zip.read(buffer); if(n<0)break; total+=n; require(total<=512L*1024*1024){"解压体积超限"}; os.write(buffer,0,n) } }
                    }
                    zip.closeEntry()
                }
            }
            require(ready(stage)){"模型不完整"}
            check(!dest.exists() || dest.deleteRecursively()); check(stage.renameTo(dest)) { "保存模型失败" }
        } finally { stage.deleteRecursively() }
    }
}
