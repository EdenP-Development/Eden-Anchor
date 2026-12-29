package com.edenpractical.anchor

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class PhotoRecordsTest {
    private val task=DailyTask("photo-demo","Example routine",8,0,TaskKind.ROUTINE)
    private val mood=DailyTask("photo-check","Example check-in",9,0,TaskKind.CHECK_IN)
    private fun thumbnail():ByteArray {
        val sample=Bitmap.createBitmap(800,400,Bitmap.Config.ARGB_8888)
        sample.eraseColor(Color.rgb(38,100,86))
        return try { PhotoRecords.prepare(sample)!! } finally { sample.recycle() }
    }
    @Test fun boundedThumbnailRoundTripAndRemoveDoesNotEraseResponse() {
        val data=JSONObject().put("responses",JSONObject().put("example",JSONObject().put("status","COMPLETE")))
        val bytes=thumbnail()
        assertTrue(bytes.size<=PhotoRecords.MAX_BYTES)
        val id=PhotoRecords.add(data,bytes)
        assertTrue(PhotoRecords.exists(data,id))
        val image=PhotoRecords.read(data,id)!!
        assertEquals(640,image.width);assertEquals(320,image.height);image.recycle()
        PhotoRecords.remove(data,id)
        assertFalse(PhotoRecords.exists(data,id))
        assertNull(PhotoRecords.read(data,id))
        assertEquals("COMPLETE",data.getJSONObject("responses").getJSONObject("example").getString("status"))
    }
    @Test fun rejectsMalformedAndExcessAttachments() {
        val data=JSONObject()
        try { PhotoRecords.add(data,byteArrayOf(1,2,3,4));fail("Invalid photo accepted") } catch (_:IllegalArgumentException) {}
        assertFalse(data.has("photos"))
        val bytes=thumbnail()
        repeat(PhotoRecords.MAX_PHOTOS){PhotoRecords.add(data,bytes)}
        assertFalse(PhotoRecords.available(data))
        try { PhotoRecords.add(data,bytes);fail("Limit exceeded") } catch (_:IllegalArgumentException) {}
        assertEquals(PhotoRecords.MAX_PHOTOS,data.getJSONObject("photos").length())
    }
    @Test fun onlyCurrentRoutineOrMedicationCanAttach() {
        val data=JSONObject()
        PrivateStore.putTasks(data,listOf(task,mood))
        val today=LocalDate.of(2026,12,29)
        assertTrue(PhotoRecords.canAttach(data,task,today,today))
        assertFalse(PhotoRecords.canAttach(data,task,today.minusDays(1),today))
        assertFalse(PhotoRecords.canAttach(data,mood,today,today))
        PrivateStore.putTasks(data,listOf(mood))
        assertFalse(PhotoRecords.canAttach(data,task,today,today))
        assertFalse(data.has("responses"))
        assertFalse(data.has("photos"))
    }
    @Test fun savedPhotoCanBeReviewedFromHistoryWithoutChangingRecord() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        val fixture=JSONObject()
        val id=PhotoRecords.add(fixture,thumbnail())
        fixture.put("responseLog",JSONArray().put(JSONObject().put("title","Example routine")
            .put("status","COMPLETE").put("time",Instant.now().toString()).put("photoId",id)))
        fun find(view:View,label:String):Button? {
            if(view is Button && view.text.toString()==label)return view
            if(view is ViewGroup)for(i in 0 until view.childCount)find(view.getChildAt(i),label)?.let{return it}
            return null
        }
        try {
            store.write(fixture)
            val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","History").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    val button=find(activity.window.decorView,"View photo")
                    assertNotNull(button);button!!.performClick()
                    assertTrue(PhotoRecords.exists(store.read(),id))
                    assertEquals(1,store.read().getJSONArray("responseLog").length())
                }
                instrumentation.waitForIdleSync()
                Thread.sleep(300)
                ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-photo-preview.png")).use { it.readBytes() }
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
}
