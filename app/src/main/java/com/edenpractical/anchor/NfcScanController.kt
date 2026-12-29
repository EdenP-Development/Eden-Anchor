package com.edenpractical.anchor

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.nfc.NfcAdapter
import android.provider.Settings
import android.widget.Toast

/** Foreground-only reader session, cancelled on leaving the screen. Never writes to a tag. */
class NfcScanController(private val activity:Activity) {
    private var dialog:AlertDialog?=null
    private var reader:NfcAdapter?=null
    fun cancel() {
        val active=dialog
        dialog=null
        runCatching { reader?.disableReaderMode(activity) }
        reader=null
        active?.dismiss()
    }
    fun scan(title:String,instructions:String,accept:(String)->Boolean,onAccepted:(String)->Unit) {
        cancel()
        val adapter=runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull()
        if(adapter==null) {
            AlertDialog.Builder(activity).setTitle("NFC unavailable").setMessage("This phone does not support NFC. You can always record your response manually.")
                .setPositiveButton("OK",null).show();return
        }
        if(!adapter.isEnabled) {
            AlertDialog.Builder(activity).setTitle("Turn on NFC").setMessage("Enable NFC in phone settings, then try again. Manual recording is always available.")
                .setNegativeButton("Cancel",null).setPositiveButton("NFC settings"){_,_->
                    runCatching { activity.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                        .onFailure { Toast.makeText(activity,"Open NFC in your phone settings.",Toast.LENGTH_LONG).show() }
                }.show();return
        }
        val active=AlertDialog.Builder(activity).setTitle(title).setMessage(instructions)
            .setNegativeButton("Cancel",null).create()
        dialog=active
        reader=adapter
        active.setOnDismissListener {
            if(dialog===active) {
                dialog=null;reader=null
                runCatching { adapter.disableReaderMode(activity) }
            }
        }
        active.show()
        try {
            adapter.enableReaderMode(activity,{ tag ->
                val fingerprint=NfcBindings.fingerprint(tag.id)
                activity.runOnUiThread {
                    if(dialog!==active || !active.isShowing || activity.isFinishing)return@runOnUiThread
                    if(fingerprint==null) active.setMessage("This tag has no supported identifier. Try another tag or cancel.")
                    else if(!accept(fingerprint)) active.setMessage("This is not the paired tag. Try again or cancel and record manually.")
                    else {
                        cancel()
                        onAccepted(fingerprint)
                    }
                }
            },NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,null)
        } catch (_:Exception) {
            cancel()
            Toast.makeText(activity,"Couldn't start NFC. You can record manually.",Toast.LENGTH_LONG).show()
        }
    }
}
