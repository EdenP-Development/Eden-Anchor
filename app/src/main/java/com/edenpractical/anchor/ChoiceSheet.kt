package com.edenpractical.anchor

import android.app.Activity
import android.app.AlertDialog
import android.view.Gravity
import android.view.WindowManager

/** Thumb-reachable native list chooser; keeps normal list focus, scrolling and cancellation. */
object ChoiceSheet {
    fun show(activity:Activity,builder:AlertDialog.Builder):AlertDialog {
        val dialog=builder.create()
        fun configure() {
            dialog.window?.apply {
                setGravity(Gravity.BOTTOM)
                if(!ScreenPrivacy.allows(activity))addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        configure()
        dialog.show()
        configure()
        dialog.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.WRAP_CONTENT)
        return dialog
    }
}
