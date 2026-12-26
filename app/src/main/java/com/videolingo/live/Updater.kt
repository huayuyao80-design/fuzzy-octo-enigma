package com.videolingo.live

import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import org.json.JSONArray

object Versions {
    fun parse(s:String):Long? {
        val v=Regex("^v?(\\d{1,4})\\.(\\d{1,4})(?:\\.(\\d{1,4}))?(?:-preview)?$").matchEntire(s)?:return null
        return v.groupValues[1].toLong()*100000000L+v.groupValues[2].toLong()*10000+(v.groupValues[3].toLongOrNull()?:0)
    }
}
class Updater(private val a:Activity,private val status:(String)->Unit) {
    private val pm=a.packageManager
    private val flags=PackageManager.GET_SIGNING_CERTIFICATES
    private val pkg=a.packageName
    private val repo="huayuyao80-design/fuzzy-octo-enigma"
    private val current get()=pm.getPackageInfo(pkg,flags)
    private fun ui(action:()->Unit){a.runOnUiThread{if(!a.isFinishing&&!a.isDestroyed)action()}}
    private fun checkFile(apk:File,tag:String){
        val next=pm.getPackageArchiveInfo(apk.path,flags)?:error("安装包解析失败")
        val old=current
        require(next.packageName==pkg && next.longVersionCode>old.longVersionCode && Versions.parse(next.versionName.orEmpty())==Versions.parse(tag)){"包名或版本不匹配"}
        fun signers(p:PackageInfo)=p.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        check(signers(old).isNotEmpty() && signers(next)==signers(old)){"签名不同，拒绝安装。请保留当前版本"}
    }
    fun checkUpdates(){
        status("正在检查 GitHub Releases…")
        Thread{
            try{
                val c=SecureFiles.connect("https://api.github.com/repos/$repo/releases?per_page=20")
                val list=try{
                    check(c.responseCode==200){"GitHub HTTP "+c.responseCode}
                    JSONArray(c.inputStream.bufferedReader().use{it.readText()})
                }finally{c.disconnect()}
                val old=Versions.parse(current.versionName.orEmpty())?:error("版本未知")
                val rel=(0 until list.length()).map{list.getJSONObject(it)}.filter{!it.optBoolean("draft") &&
                    (Versions.parse(it.optString("tag_name"))?:0)>old}.maxByOrNull{Versions.parse(it.getString("tag_name"))!!}
                if(rel==null){ui{status("当前已是最新可用版本")};return@Thread}
                val tag=rel.getString("tag_name")
                val values=rel.getJSONArray("assets")
                val asset=(0 until values.length()).map{values.getJSONObject(it)}.firstOrNull{
                    it.getString("name")=="VideoLingoLive-V"+tag.removePrefix("v").removeSuffix("-preview")+".apk"
                }?:error("未找到适配的 ARM64 安装包")
                val sha=asset.getString("digest").removePrefix("sha256:")
                val url=asset.getString("browser_download_url")
                require(url=="https://github.com/$repo/releases/download/$tag/"+asset.getString("name"))
                ui{
                    status("发现 $tag")
                    AlertDialog.Builder(a).setTitle("新版本 $tag · ${asset.getLong("size")/1048576} MiB")
                        .setMessage(rel.optString("body").take(1200)).setNegativeButton("稍后",null)
                        .setPositiveButton("下载并校验"){_,_->download(url,tag,sha)}.show()
                }
            }catch(e:Exception){ui{status("检查更新失败 · "+e.message)}}
        }.start()
    }
    private fun download(url:String,tag:String,sha:String){
        Thread{
            try{
                val dir=File(a.cacheDir,"updates").apply{mkdirs()}
                val apk=File(dir,"$tag.apk")
                SecureFiles.download(url,apk,sha,700_000_000L){m->ui{status(m)}}
                checkFile(apk,tag)
                ui{
                    status("版本、SHA-256 和签名校验通过")
                    AlertDialog.Builder(a).setTitle("安装 $tag？").setMessage("由 Android 再次确认安装。如需授权此来源，请授权后再次点检查更新。")
                        .setPositiveButton("继续"){_,_->runCatching{
                            if(!pm.canRequestPackageInstalls())a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:$pkg")))
                            else a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(a,"$pkg.updates",apk),"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                        }.onFailure{status("打开系统安装器失败 · "+it.message)}}
                        .setNegativeButton("取消",null).show()
                }
            }catch(e:Exception){ui{status("未安装 · "+e.message)}}
        }.start()
    }
}
