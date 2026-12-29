package com.edenpractical.anchor

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GuidedSetupTest {
    private fun findButton(view:View,label:String):Button? {
        if(view is Button && view.text.toString()==label)return view
        if(view is ViewGroup) for(i in 0 until view.childCount) findButton(view.getChildAt(i),label)?.let { return it }
        return null
    }
    private fun findNote(view:View):EditText? {
        if(view is EditText)return view
        if(view is ViewGroup) for(i in 0 until view.childCount) findNote(view.getChildAt(i))?.let { return it }
        return null
    }
    @Test fun firstTaskChooserKeepsAllCategoriesAndCancelDoesNotWrite() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        try {
            store.write(JSONObject())
            val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    fun tap(label:String) { findButton(activity.window.decorView,label)!!.performClick() }
                    tap("+ Add your first task")
                    val root=activity.window.decorView
                    for(label in listOf("Add routine","Add medication","Add check-in","Choose an example","Back to Today")) assertNotNull(label,findButton(root,label))
                }
                i.waitForIdleSync()
                Thread.sleep(350)
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-task-setup.png")).use { it.readBytes() }
                i.runOnMainSync {
                    findButton(activity.window.decorView,"Back to Today")!!.performClick()
                    assertNotNull(findButton(activity.window.decorView,"+ Add your first task"))
                    assertTrue(PrivateStore.tasks(store.read()).isEmpty())
                    assertFalse(store.read().has("responses"))
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
    @Test fun optionalNoteCanBeRevealedAndSavedWithChosenMood() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        try {
            store.write(JSONObject())
            val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Check-in").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    val root=activity.window.decorView
                    val note=findNote(root)!!
                    assertEquals(View.GONE,note.visibility)
                    findButton(root,"Okay")!!.performClick()
                    findButton(root,"Add a note (optional)")!!.performClick()
                    assertEquals(View.VISIBLE,note.visibility)
                    note.setText("Fictional note")
                    assertFalse(store.read().has("checkIns"))
                    findButton(root,"Save check-in")!!.performClick()
                    val entries=store.read().getJSONArray("checkIns")
                    assertEquals(1,entries.length())
                    assertEquals(3,entries.getJSONObject(0).getInt("mood"))
                    assertEquals("Fictional note",entries.getJSONObject(0).getString("note"))
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
}
