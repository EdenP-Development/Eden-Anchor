package com.edenpractical.anchor

import android.app.Activity
import android.content.Context
import android.view.WindowManager

/** Owner-requested screenshot access; the choice is local to this installation. */
object ScreenPrivacy {
    private const val PREFS="anchor_screen_privacy"
    private const val ALLOW="allow_screenshots"
    fun allows(context:Context)=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getBoolean(ALLOW,true)
    fun setAllowed(context:Context,allowed:Boolean){
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putBoolean(ALLOW,allowed).apply()
    }
    fun apply(dialog:android.app.AlertDialog){
        dialog.window?.let { window->
            if(allows(dialog.context))window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    fun apply(activity:Activity){
        if(allows(activity))activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
