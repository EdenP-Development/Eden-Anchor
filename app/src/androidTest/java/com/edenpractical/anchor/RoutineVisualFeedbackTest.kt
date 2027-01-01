package com.edenpractical.anchor

import android.content.Intent
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ScaleDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class RoutineVisualFeedbackTest {
    private fun views(view:View):List<View> =
        listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    @Test fun progressCountsRecordedAnswersWithoutCallingSkippedComplete() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val previous=store.read()
        val day=LocalDate.now()
        val fixture=JSONObject()
        val first=DailyTask("first","Synthetic complete",8,0,TaskKind.ROUTINE,false)
        val second=DailyTask("second","Synthetic skipped",9,0,TaskKind.ROUTINE,false)
        val third=DailyTask("third","Synthetic not recorded",10,0,TaskKind.ROUTINE,false)
        PrivateStore.putTasks(fixture,listOf(first,second,third))
        val responses=JSONObject()
        for((task,status) in listOf(first to Response.COMPLETE,second to Response.SKIPPED)) {
            responses.put(task.key(day),JSONObject().put("status",status.name).put("title",task.title).put("time",Instant.now().toString()))
        }
        fixture.put("responses",responses)
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("anchor_tab","Today"))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    fun current()=views(activity.window.decorView)
                    val progress=current().filterIsInstance<ProgressBar>().single { it.contentDescription=="2 of 3 recorded" }
                    assertEquals(3,progress.max)
                    assertEquals(2,progress.progress)
                    val layers=progress.progressDrawable as LayerDrawable
                    assertNotNull(layers.findDrawableByLayerId(android.R.id.background))
                    assertTrue(layers.findDrawableByLayerId(android.R.id.progress) is ScaleDrawable)
                    val show=current().filterIsInstance<Button>().single { it.text.toString()=="See my answers (2)" }
                    show.performClick()
                    val labels=current().filterIsInstance<TextView>().map { it.text.toString() }
                    assertTrue(labels.contains("Complete"))
                    assertTrue(labels.contains("Skipped"))
                    assertTrue(labels.contains("Synthetic not recorded"))
                    assertFalse(labels.contains("You checked in on everything today"))
                    assertEquals(fixture.toString(),store.read().toString())
                }
            } finally { i.runOnMainSync { activity.finish() };i.waitForIdleSync() }
        } finally { store.write(previous) }
    }
}
