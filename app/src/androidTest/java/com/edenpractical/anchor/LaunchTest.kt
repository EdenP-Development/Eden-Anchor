package com.edenpractical.anchor
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class LaunchTest {
    @Test fun qaScreenshotsAndPrimaryNavigationWork() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val activity=instrumentation.startActivitySync(Intent(instrumentation.targetContext,MainActivity::class.java)
            .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                fun button(view:View,label:String):Button? {
                    if(view is Button && view.text.toString()==label) return view
                    if(view is ViewGroup) for(i in 0 until view.childCount) button(view.getChildAt(i),label)?.let { return it }
                    return null
                }
                fun hasText(view:View,label:String):Boolean =
                    (view is TextView && view.text.toString()==label) ||
                    (view is ViewGroup && (0 until view.childCount).any { hasText(view.getChildAt(it),label) })
                fun tap(label:String) {
                    val target=button(activity.window.decorView,label)
                    assertNotNull("Missing action: "+label,target)
                    target!!.performClick()
                }
                assertEquals(0,activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
                assertTrue("My routine remains the main destination",hasText(activity.window.decorView,"My routine"))
                assertNotNull("Quick check-in remains accessible",button(activity.window.decorView,"Quick check-in"))
                assertFalse(hasText(activity.window.decorView,"About & updates"))
                assertFalse(hasText(activity.window.decorView,"Help & setup"))
                if(!Reminders.notificationsAvailable(activity) || !Reminders.exactAvailable(activity)) {
                    tap("Reminder settings")
                    assertTrue(hasText(activity.window.decorView,"Test a reminder"))
                    tap("Back to Today")
                } else assertNull(button(activity.window.decorView,"Reminder settings"))
                tap("Settings");tap("Reminder settings")
                assertTrue(hasText(activity.window.decorView,"Test a reminder"))
                tap("Back to Settings");tap("Back to my notebook")
                tap("Check-in")
                assertTrue(hasText(activity.window.decorView,"Save check-in"))
                tap("Okay")
                assertTrue(button(activity.window.decorView,"Okay")!!.isSelected)
                tap("Good")
                assertFalse(button(activity.window.decorView,"Okay")!!.isSelected)
                assertTrue(button(activity.window.decorView,"Good")!!.isSelected)
                tap("Notebooks")
                assertTrue("Notebook shelf is a primary destination",hasText(activity.window.decorView,"My notebooks"))
                assertNotNull("Daily journal is directly reachable",button(activity.window.decorView,"My daily journal"))
                tap("My daily journal")
                assertNotNull("A notebook can be written in directly",button(activity.window.decorView,"+ New page"))
                tap("History")
                assertTrue("History remains accessible",hasText(activity.window.decorView,"History"))
                assertNotNull("Mood trend remains accessible",button(activity.window.decorView,"Mood over time"))
                tap("Plan")
                assertTrue(hasText(activity.window.decorView,"My support plan"))
                assertTrue(hasText(activity.window.decorView,"My warning signs"))
                assertNotNull(button(activity.window.decorView,"Edit"))
                assertTrue(hasText(activity.window.decorView,"Reach out"))
                tap("Settings");tap("Help & setup")
                assertTrue(hasText(activity.window.decorView,"Go to my schedule"))
                tap("Today")
                assertTrue(hasText(activity.window.decorView,"My routine"))
            }
        } finally {instrumentation.runOnMainSync{activity.finish()}}
    }
    @Test fun todayScreenOpens() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val activity=instrumentation.startActivitySync(Intent(instrumentation.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                fun contains(view:View):Boolean = (view is TextView && view.text.toString()=="Eden Anchor") ||
                    (view is ViewGroup && (0 until view.childCount).any{contains(view.getChildAt(it))})
                assertTrue(contains(activity.window.decorView))
            }
        } finally {instrumentation.runOnMainSync{activity.finish()}}
    }
}
