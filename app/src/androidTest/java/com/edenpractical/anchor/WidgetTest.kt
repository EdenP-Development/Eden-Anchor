package com.edenpractical.anchor

import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetTest {
    @Test fun genericShortcutsInflate() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context=instrumentation.targetContext
            val root=AnchorWidget.views(context).apply(context,FrameLayout(context))
            assertEquals(context.getString(R.string.app_name),root.findViewById<TextView>(R.id.widget_title).text.toString())
            assertEquals(context.getString(R.string.widget_today),root.findViewById<TextView>(R.id.widget_today).text.toString())
            assertEquals(context.getString(R.string.widget_check_in),root.findViewById<TextView>(R.id.widget_check_in).text.toString())
            assertEquals(context.getString(R.string.widget_plan),root.findViewById<TextView>(R.id.widget_plan).text.toString())
        }
    }
}
