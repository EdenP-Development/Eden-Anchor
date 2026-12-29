package com.edenpractical.anchor

import android.widget.FrameLayout
import org.json.JSONObject
import java.time.LocalDate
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
            val root=AnchorWidget.views(context,JSONObject(),LocalDate.now()).apply(context,FrameLayout(context))
            assertEquals(AnchorWidget.PRIVATE_TEXT,root.findViewById<TextView>(R.id.widget_summary).text.toString())
            assertEquals(context.getString(R.string.app_name),root.findViewById<TextView>(R.id.widget_title).text.toString())
            assertEquals(context.getString(R.string.widget_today),root.findViewById<TextView>(R.id.widget_today).text.toString())
            assertEquals(context.getString(R.string.widget_check_in),root.findViewById<TextView>(R.id.widget_check_in).text.toString())
            assertEquals(context.getString(R.string.widget_plan),root.findViewById<TextView>(R.id.widget_plan).text.toString())
        }
    }
    @Test fun progressIsOptInAndNeverIncludesTaskContent() {
        val day=LocalDate.of(2026,12,29)
        val task=DailyTask("demo-private","Example private task",8,0,TaskKind.MEDICATION)
        val task2=DailyTask("demo-routine","Example private routine",9,0,TaskKind.ROUTINE)
        val data=JSONObject()
        PrivateStore.putTasks(data,listOf(task,task2))
        data.put("responses",JSONObject().put(task.key(day),JSONObject().put("status","UNSURE")
            .put("title",task.title)).put(task2.key(day.minusDays(1)),JSONObject().put("status","COMPLETE")))
        assertEquals(AnchorWidget.PRIVATE_TEXT,AnchorWidget.summary(data,day))
        data.put(AnchorWidget.PROGRESS_KEY,true)
        val summary=AnchorWidget.summary(data,day)
        assertTrue(summary.contains("1 of 2 recorded"))
        assertFalse(summary.contains("private"))
        assertFalse(summary.contains("UNSURE"))
        assertTrue(AnchorWidget.summary(data,day.plusDays(1)).contains("0 of 2 recorded"))
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context=instrumentation.targetContext
            val root=AnchorWidget.views(context,data,day).apply(context,FrameLayout(context))
            assertEquals(summary,root.findViewById<TextView>(R.id.widget_summary).text.toString())
        }
        data.put(AnchorWidget.PROGRESS_KEY,false)
        assertEquals(AnchorWidget.PRIVATE_TEXT,AnchorWidget.summary(data,day))
    }
    @Test fun missingOrMalformedStoreFailsClosed() {
        val day=LocalDate.of(2026,12,29)
        assertEquals(AnchorWidget.PRIVATE_TEXT,AnchorWidget.summary(null,day))
        val bad=JSONObject().put(AnchorWidget.PROGRESS_KEY,true).put("tasks",org.json.JSONArray().put("bad"))
        assertEquals(AnchorWidget.PRIVATE_TEXT,AnchorWidget.summary(bad,day))
    }
}
