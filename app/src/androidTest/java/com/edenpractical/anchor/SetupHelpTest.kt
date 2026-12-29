package com.edenpractical.anchor

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SetupHelpTest {
    @Test fun setupHubOffersDirectActionsAndOptionalInstructions() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        fun find(view:View,label:String):TextView? {
            if(view is TextView && view.text.toString()==label)return view
            if(view is ViewGroup) for(n in 0 until view.childCount) find(view.getChildAt(n),label)?.let { return it }
            return null
        }
        try {
            store.write(JSONObject())
            val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    assertNull(find(activity.window.decorView,"Setup & help"))
                    (find(activity.window.decorView,"Settings") as Button).performClick()
                    (find(activity.window.decorView,"Help & setup") as Button).performClick()
                    val root=activity.window.decorView
                    assertNotNull(find(root,"Nothing planned yet"))
                    assertNotNull(find(root,"Add a task"))
                    assertNotNull(find(root,"Reminder settings"))
                    assertNotNull(find(root,"Open support plan"))
                    val widget=find(root,"Show daily recording counts on widget") as CheckBox
                    assertFalse(widget.isChecked)
                    assertFalse(store.read().optBoolean(AnchorWidget.PROGRESS_KEY,false))
                    assertTrue(PrivateStore.tasks(store.read()).isEmpty())
                }
                i.waitForIdleSync()
                Thread.sleep(350)
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-setup-help.png")).use { it.readBytes() }
                i.runOnMainSync {
                    fun tap(label:String) { (find(activity.window.decorView,label) as Button).performClick() }
                    tap("Record a task or feeling +")
                    assertNotNull(find(activity.window.decorView,"Record a task or feeling −"))
                    assertTrue(find(activity.window.decorView,"Open check-in")!!.isShown)
                    tap("Record a task or feeling −")
                    assertFalse(find(activity.window.decorView,"Open check-in")!!.isShown)
                    tap("Add a task")
                    assertNotNull(find(activity.window.decorView,"Add medication"))
                    tap("Back to Today")
                    assertTrue(PrivateStore.tasks(store.read()).isEmpty())
                    assertFalse(store.read().has("responses"))
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
}
