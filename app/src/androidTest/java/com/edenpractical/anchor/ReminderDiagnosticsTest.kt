package com.edenpractical.anchor

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderDiagnosticsTest {
    @Test fun diagnosticScreenAndRefreshDoNotChangeRecords() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val store=PrivateStore(context)
        val before=store.read().toString()
        val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
            .putExtra("anchor_tab","Reminders").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun labels(view:View):List<TextView> {
            if(view is TextView) return listOf(view)
            if(view is ViewGroup) return (0 until view.childCount).flatMap { labels(view.getChildAt(it)) }
            return emptyList()
        }
        try {
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                val views=labels(activity.window.decorView)
                val words=views.map { it.text.toString() }
                assertTrue(words.any { it.startsWith("Precise alarms") })
                assertTrue(words.any { it.startsWith("Sound:") })
                assertTrue(words.any { it.startsWith("Vibration:") })
                assertTrue(words.contains("Open reminder sound settings"))
                assertTrue(words.contains("Test a reminder"))
                (views.first { it.text=="Refresh scheduled reminders" } as Button).performClick()
                assertEquals(before,store.read().toString())
            }
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }
    @Test fun testReceiptExplainsRecordedOutcomeWithoutClaimingPhysicalDelivery() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val before=PrivateStore(context).read().toString()
        val id=ReminderTestReceipt.begin(context,System.currentTimeMillis()-1000)
        try {
            assertTrue(ReminderTestReceipt.finish(context,id,ReminderTestReceipt.State.POST_REQUESTED))
            val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Reminders").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    fun labels(view:View):List<String> {
                        if(view is TextView)return listOf(view.text.toString())
                        if(view is ViewGroup)return (0 until view.childCount).flatMap { labels(view.getChildAt(it)) }
                        return emptyList()
                    }
                    val lines=labels(activity.window.decorView)
                    assertTrue(lines.contains("Test alert requested"))
                    assertTrue(lines.any { it.contains("actually saw, heard or felt it") })
                    assertEquals(before,PrivateStore(context).read().toString())
                    fun scroll(v:View):android.widget.ScrollView? {
                        if(v is android.widget.ScrollView)return v
                        if(v is ViewGroup)for(n in 0 until v.childCount)scroll(v.getChildAt(n))?.let{return it}
                        return null
                    }
                    scroll(activity.window.decorView)?.post { scroll(activity.window.decorView)?.fullScroll(View.FOCUS_DOWN) }
                }
                i.waitForIdleSync()
                Thread.sleep(350)
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-reminder-receipt.png")).use { it.readBytes() }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { ReminderTestReceipt.clear(context) }
    }
}
