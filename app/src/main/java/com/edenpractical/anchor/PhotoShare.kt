package com.edenpractical.anchor

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

/** Only deliberately exported thumbnails, never the encrypted record or its other contents. */
object PhotoShare {
    const val TTL_MS=10*60*1000L
    private const val DIRECTORY="anchor-photo-share"
    private const val ROOT="anchor_photo"
    private val FILE_NAME=Regex("anchor-[0-9a-f-]{36}\\.jpg")
    private fun directory(context:Context)=File(context.cacheDir,DIRECTORY)
    private fun authority(context:Context)=context.packageName+".photo-share"
    fun currentFile(context:Context,uri:Uri,now:Long=System.currentTimeMillis()):File? {
        val parts=uri.pathSegments
        if(uri.scheme!="content"||uri.authority!=authority(context)||parts.size!=2||parts[0]!=ROOT||!FILE_NAME.matches(parts[1]))return null
        val file=File(directory(context),parts[1])
        val age=now-file.lastModified()
        return file.takeIf { it.isFile && it.length() in 1L..PhotoRecords.MAX_BYTES.toLong() && age in 0L..TTL_MS }
    }
    fun cleanup(context:Context,all:Boolean=false,now:Long=System.currentTimeMillis()) {
        directory(context).listFiles()?.filter { FILE_NAME.matches(it.name) }?.forEach { file ->
            if(all || now-file.lastModified() !in 0L..TTL_MS) {
                runCatching { context.revokeUriPermission(FileProvider.getUriForFile(context,authority(context),file),Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                file.delete()
            }
        }
    }
    fun prepare(context:Context,data:JSONObject,id:String):Uri {
        val bytes=PhotoRecords.readBytes(data,id) ?: throw IllegalArgumentException("Photo unavailable")
        val app=context.applicationContext
        cleanup(app)
        val folder=directory(app)
        require(folder.isDirectory || folder.mkdirs())
        require((folder.listFiles()?.count { FILE_NAME.matches(it.name) } ?: 0)<8)
        val file=File(folder,"anchor-${UUID.randomUUID()}.jpg")
        try {
            file.outputStream().use { it.write(bytes) }
            val uri=FileProvider.getUriForFile(app,authority(app),file)
            Handler(Looper.getMainLooper()).postDelayed({ cleanup(app) },TTL_MS+1000)
            return uri
        } catch(e:Exception) { file.delete();throw e }
    }
    fun intent(context:Context,uri:Uri):Intent {
        require(currentFile(context,uri)!=null)
        return Intent(Intent.ACTION_SEND).apply {
            type="image/jpeg"
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData=ClipData.newUri(context.contentResolver,"Photo attachment",uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

/** FileProvider grants still apply; additionally reject expired, modified-mode and wrong-path opens. */
class AnchorPhotoProvider:FileProvider() {
    override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor {
        val app=context ?: throw FileNotFoundException("Unavailable")
        if(mode!="r" || PhotoShare.currentFile(app,uri)==null)throw FileNotFoundException("Unavailable")
        return super.openFile(uri,mode) ?: throw FileNotFoundException("Unavailable")
    }
}
