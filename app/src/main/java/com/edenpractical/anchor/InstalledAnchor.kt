package com.edenpractical.anchor

import android.content.Context
import android.os.Build

data class InstalledAnchor(val versionName:String,val versionCode:Long,val disposable:Boolean) {
    val displayVersion get()="Version $versionName ($versionCode)"
    val channel get()=if(disposable) "Disposable test build" else "Internal build"
    companion object {
        @Suppress("DEPRECATION")
        fun read(context:Context):InstalledAnchor {
            val info=context.packageManager.getPackageInfo(context.packageName,0)
            val version=if(Build.VERSION.SDK_INT>=28) info.longVersionCode else info.versionCode.toLong()
            return InstalledAnchor(info.versionName.orEmpty().ifBlank { "Unknown" },version,context.packageName.endsWith(".qa"))
        }
    }
}
