package com.edenpractical.anchor
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class LaunchTest {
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
