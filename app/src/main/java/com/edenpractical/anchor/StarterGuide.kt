package com.edenpractical.anchor

import android.content.Context
import android.net.Uri
import java.io.FileNotFoundException

/** Bundled generic instructions only. No access to records or other user data. */
object StarterGuide {
    const val NAME="Eden-Anchor-Starter-Instructions.txt"
    fun text(context:Context):String =
        context.resources.openRawResource(R.raw.eden_anchor_profile_prompt).bufferedReader(Charsets.UTF_8).use { it.readText() }

    fun save(context:Context,destination:Uri) {
        require(destination.scheme=="content")
        context.resources.openRawResource(R.raw.eden_anchor_profile_prompt).use { input ->
            val output=context.contentResolver.openOutputStream(destination,"wt") ?: throw FileNotFoundException("No destination")
            output.use { input.copyTo(it) }
        }
    }
}
