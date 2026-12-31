package com.edenpractical.anchor

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.AtomicFile
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileNotFoundException

/** Static bundled guide only; no access to PrivateStore, preferences or user files. */
object GuideShare {
    const val NAME="Eden-Anchor-A-Little-Guide.pdf"
    private const val DIR="anchor-guide-share"
    private const val ROOT="anchor_guide"
    private fun authority(context:Context)=context.packageName+".guide-share"
    private fun file(context:Context)=File(File(context.cacheDir,DIR),NAME)
    fun allowed(context:Context,uri:Uri):Boolean =
        uri.scheme=="content" && uri.authority==authority(context) &&
            uri.pathSegments==listOf(ROOT,NAME) && file(context).isFile
    fun prepare(context:Context):Uri {
        val output=file(context)
        require(output.parentFile!!.isDirectory || output.parentFile!!.mkdirs())
        val atomic=AtomicFile(output)
        val stream=atomic.startWrite()
        try {
            context.resources.openRawResource(R.raw.eden_anchor_guide).use { input -> input.copyTo(stream) }
            atomic.finishWrite(stream)
        } catch(e:Exception) { atomic.failWrite(stream);throw e }
        return FileProvider.getUriForFile(context,authority(context),output)
    }
    fun intent(context:Context,uri:Uri):Intent {
        require(allowed(context,uri))
        return Intent(Intent.ACTION_SEND).apply {
            type="application/pdf"
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData=ClipData.newUri(context.contentResolver,"Eden Anchor guide",uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    fun viewIntent(context:Context,uri:Uri):Intent {
        require(allowed(context,uri))
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri,"application/pdf")
            clipData=ClipData.newUri(context.contentResolver,"Eden Anchor guide",uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    fun save(context:Context,destination:Uri) {
        require(destination.scheme=="content")
        context.resources.openRawResource(R.raw.eden_anchor_guide).use { input ->
            val output=context.contentResolver.openOutputStream(destination,"wt")
                ?: throw FileNotFoundException("No destination")
            output.use { input.copyTo(it) }
        }
    }
}
class AnchorGuideProvider:FileProvider() {
    override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor {
        val app=context?:throw FileNotFoundException("Unavailable")
        if(mode!="r" || !GuideShare.allowed(app,uri))throw FileNotFoundException("Unavailable")
        return super.openFile(uri,mode)?:throw FileNotFoundException("Unavailable")
    }
}