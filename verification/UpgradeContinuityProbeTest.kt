package com.edenpractical.anchor

import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

/** Only copied into synthetic instrumentation builds by the upgrade workflow. */
@RunWith(AndroidJUnit4::class)
class UpgradeContinuityProbeTest {
    private val i=InstrumentationRegistry.getInstrumentation()
    private val ctx=i.targetContext
    private val store=PrivateStore(ctx)
    private val day=LocalDate.of(2026,1,2)
    private val time=Instant.parse("2026-01-02T09:00:00Z")
    private val task=DailyTask("synthetic-check","Synthetic check-in",9,0,TaskKind.CHECK_IN,true)
    private fun snapshot():JSONObject {
        val data=JSONObject().put("plan",JSONObject().put("warning","Synthetic warning sign"))
        PrivateStore.putTasks(data,listOf(task))
        CheckInRecords.save(data,4,"Synthetic feeling",time,task,day)
        JournalEntries.write(data,JournalEntry("synthetic-entry",NotebookKind.GOOD,"Synthetic journal","Synthetic journal body",time,true))
        ResourceShelf.write(data,SavedResource("synthetic-tool",ResourceKind.BOOK,"Synthetic book","","Synthetic note",true))
        PersonalAnchors.write(data,PersonalAnchor("synthetic-anchor",AnchorKind.GOAL,"Synthetic goal","Synthetic anchor body","",true))
        PersonalAnchors.setPreview(data,true)
        SupportPeople.write(data,SupportPerson("synthetic-person","Synthetic supporter","Friend","",setOf(SupportSituation.LISTENING),"Listening","No late calls","Afternoon"))
        data.put("showConsistency",false)
        return data
    }
    @Test fun seedOldVersion() {
        assertTrue(ctx.packageName.endsWith(".qa"))
        assertEquals(100090,ctx.packageManager.getPackageInfo(ctx.packageName,0).versionCode)
        assertEquals(0,store.read().length())
        val fixture=snapshot()
        val bitmap=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888).apply { eraseColor(0xffC6E7DF.toInt()) }
        val photo=try { PhotoRecords.prepare(bitmap)!! } finally { bitmap.recycle() }
        val id=PhotoRecords.add(fixture,photo)
        assertNotNull(PhotoRecords.read(fixture,id))
        store.write(fixture)
        assertEquals(fixture.toString(),store.read().toString())
    }
    @Test fun verifyAfterReplacement() {
        assertTrue(ctx.packageName.endsWith(".qa"))
        assertEquals(100091,ctx.packageManager.getPackageInfo(ctx.packageName,0).versionCode)
        val data=store.read()
        val expected=snapshot()
        val actual=JSONObject(data.toString())
        val photos=actual.getJSONObject("photos")
        assertEquals(1,photos.length())
        val id=photos.keys().next()
        val bitmap=PhotoRecords.read(data,id)
        assertNotNull(bitmap)
        assertEquals(8,bitmap!!.width)
        assertEquals(8,bitmap.height)
        bitmap.recycle()
        actual.remove("photos")
        assertEquals(expected.toString(),actual.toString())
        val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
            .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun find(v:View,label:String):Boolean {
            if(v is TextView && v.text.toString()==label)return true
            if(v is ViewGroup)for(n in 0 until v.childCount)if(find(v.getChildAt(n),label))return true
            return false
        }
        try {
            i.waitForIdleSync()
            i.runOnMainSync {
                assertTrue(find(activity.window.decorView,"My routine"))
                assertTrue(find(activity.window.decorView,"Synthetic check-in"))
            }
            assertEquals(data.toString(),store.read().toString())
        } finally { i.runOnMainSync { activity.finish() } }
    }
}