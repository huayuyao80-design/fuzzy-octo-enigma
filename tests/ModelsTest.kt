import com.videolingo.live.Models
import java.io.*
import java.util.zip.*
import kotlin.io.path.createTempDirectory
fun archive(entries:List<String>):ByteArray { val out=ByteArrayOutputStream();ZipOutputStream(out).use{z->entries.forEach{z.putNextEntry(ZipEntry(it));z.write(byteArrayOf(1));z.closeEntry()}};return out.toByteArray() }
fun main(){
 val root=createTempDirectory().toFile();val id=Models.ids.getValue("en");val good=listOf("am/final.mdl","conf/model.conf","conf/mfcc.conf","graph/HCLr.fst","graph/Gr.fst").map{"$id/$it"}
 try {
  check(!Models.ready(Models.path(root,"en")))
  for(bad in listOf(listOf("../escape"),listOf("$id/../../escape"),listOf("$id/..\\escape"),listOf("$id/am/final.mdl"),listOf("wrong/am/final.mdl"))) {
   check(runCatching{Models.install(root,"en",archive(bad).inputStream())}.isFailure);check(!Models.path(root,"en").exists());check(root.listFiles()!!.isEmpty())
  }
  Models.install(root,"en",archive(good).inputStream());check(Models.ready(Models.path(root,"en")))
  Models.install(root,"en",archive(emptyList()).inputStream());check(Models.ready(Models.path(root,"en")))
  println("PASS: 8 scenarios; model ZIP handling only; no AI/Android runtime tested")
 }finally{root.deleteRecursively()}
}
