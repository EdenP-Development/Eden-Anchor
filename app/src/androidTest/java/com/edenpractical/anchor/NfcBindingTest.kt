package com.edenpractical.anchor

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class NfcBindingTest {
    private val task=DailyTask("example-med","Example medication",8,0,TaskKind.MEDICATION)
    private val other=DailyTask("example-routine","Example routine",9,0,TaskKind.ROUTINE)
    private val check=DailyTask("example-check","Example check-in",10,0,TaskKind.CHECK_IN)
    private val tag=NfcBindings.fingerprint(byteArrayOf(1,2,3,4))!!
    private val different=NfcBindings.fingerprint(byteArrayOf(4,3,2,1))!!
    private fun fixture()=JSONObject().also { PrivateStore.putTasks(it,listOf(task,other,check)) }

    @Test fun pairNeverWritesAResponseAndRejectsWrongTag() {
        val data=fixture()
        NfcBindings.bind(data,task.id,tag)
        assertEquals(64,tag.length)
        assertTrue(NfcBindings.matches(data,task.id,tag))
        assertFalse(NfcBindings.matches(data,task.id,different))
        assertFalse(NfcBindings.matches(data,other.id,tag))
        assertFalse(data.has("responses"))
        assertFalse(data.has("responseLog"))
        assertFalse(data.toString().contains("01020304"))
    }
    @Test fun assistOnlyForCurrentTaskDayAndBinding() {
        val data=fixture()
        val today=LocalDate.of(2026,12,29)
        NfcBindings.bind(data,task.id,tag)
        assertTrue(NfcBindings.canAssist(data,task,today,today,tag))
        assertFalse(NfcBindings.canAssist(data,task,today.minusDays(1),today,tag))
        assertFalse(NfcBindings.canAssist(data,other,today,today,tag))
        NfcBindings.bind(data,task.id,different)
        assertFalse(NfcBindings.canAssist(data,task,today,today,tag))
        NfcBindings.remove(data,task.id)
        assertFalse(NfcBindings.canAssist(data,task,today,today,different))
        assertFalse(data.has("responses"))
    }
    @Test fun rejectsUnsupportedTagsAndMoodTasks() {
        assertNull(NfcBindings.fingerprint(byteArrayOf()))
        assertNull(NfcBindings.fingerprint(ByteArray(33)))
        assertNull(NfcBindings.fingerprint(null))
        val data=fixture()
        try { NfcBindings.bind(data,check.id,tag);fail("Mood task accepted") } catch (_:IllegalArgumentException) {}
        try { NfcBindings.bind(data,task.id,"bad");fail("Bad fingerprint accepted") } catch (_:IllegalArgumentException) {}
        assertNull(NfcBindings.read(data,check.id))
        assertNull(NfcBindings.read(data,task.id))
    }
    @Test fun pairedTaskShowsScanAndManualResponseWithoutRecording() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        val data=JSONObject()
        PrivateStore.putTasks(data,listOf(task))
        NfcBindings.bind(data,task.id,tag)
        fun button(view:View,label:String):Button? {
            if(view is Button && view.text.toString()==label)return view
            if(view is ViewGroup)for(i in 0 until view.childCount)button(view.getChildAt(i),label)?.let{return it}
            return null
        }
        try {
            store.write(data)
            val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    assertNotNull(button(activity.window.decorView,"Scan NFC tag"))
                    assertNotNull(button(activity.window.decorView,"Did you take it?"))
                    assertFalse(store.read().has("responses"))
                }
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally { Reminders.cancel(context,task);store.write(original) }
    }
}
