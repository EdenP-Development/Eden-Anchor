package com.edenpractical.anchor

import android.content.Intent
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
}
