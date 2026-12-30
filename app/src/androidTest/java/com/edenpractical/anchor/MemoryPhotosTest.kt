package com.edenpractical.anchor

import android.graphics.Bitmap
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import android.widget.ScrollView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class MemoryPhotosTest {
    @Test fun memoriesAreLocalAndIndependentOfTaskPhotos() {
        val bitmap=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888)
        val bytes=PhotoRecords.prepare(bitmap)!!
        bitmap.recycle()
        val data=JSONObject().put("plan",JSONObject().put("warning","Synthetic"))
        val taskPhoto=PhotoRecords.add(data,bytes)
        val first=MemoryPhotos.add(data,bytes,"An ordinary day")
        val second=MemoryPhotos.add(data,bytes,"")
        val day=LocalDate.of(2026,1,1)
        assertNull(MemoryPhotos.preview(data,day))
        MemoryPhotos.setPreview(data,true)
        assertNotEquals(MemoryPhotos.preview(data,day)?.id,MemoryPhotos.preview(data,day.plusDays(1))?.id)
        assertEquals(MemoryPhotos.preview(data,day)?.id,MemoryPhotos.preview(data,day.plusDays(2))?.id)
        assertEquals(listOf(first,second),MemoryPhotos.list(data).map { it.id })
        val roundTrip=JSONObject(data.toString())
        val image=MemoryPhotos.read(roundTrip,first)
        assertNotNull(image)
        image?.recycle()
        MemoryPhotos.remove(data,first)
        assertNull(MemoryPhotos.read(data,first))
        assertTrue(PhotoRecords.exists(data,taskPhoto))
        assertEquals("Synthetic",data.getJSONObject("plan").getString("warning"))
    }
    @Test fun rejectsMalformedImageAndCapsStoredMemories() {
        val bitmap=Bitmap.createBitmap(4,4,Bitmap.Config.ARGB_8888)
        val bytes=PhotoRecords.prepare(bitmap)!!
        bitmap.recycle()
        val data=JSONObject()
        assertThrows(IllegalArgumentException::class.java) { MemoryPhotos.add(data,byteArrayOf(1,2,3),"") }
        assertThrows(IllegalArgumentException::class.java) { MemoryPhotos.add(data,bytes,"x".repeat(101)) }
        repeat(MemoryPhotos.MAX_ITEMS) { MemoryPhotos.add(data,bytes,"") }
        assertFalse(MemoryPhotos.available(data))
        assertThrows(IllegalArgumentException::class.java) { MemoryPhotos.add(data,bytes,"") }
    }
    @Test fun userControlsTodayMemoryPreview() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val before=store.read()
        val bitmap=Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888).apply { eraseColor(0xffC6E7DF.toInt()) }
        val bytes=PhotoRecords.prepare(bitmap)!!
        bitmap.recycle()
        val fixture=JSONObject()
        MemoryPhotos.add(fixture,bytes,"Synthetic memory")
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String):TextView? {
                if(v is TextView && v.text.toString()==label)return v
                if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
                return null
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    assertNull(find(activity.window.decorView,"Synthetic memory"))
                    (find(activity.window.decorView,"Plan") as Button).performClick()
                    (find(activity.window.decorView,"Open My Anchors") as Button).performClick()
                    assertNotNull(find(activity.window.decorView,"+ Add a photo"))
                    (find(activity.window.decorView,"Show a little memory on Today") as CheckBox).performClick()
                    (find(activity.window.decorView,"Today") as Button).performClick()
                    assertNotNull(find(activity.window.decorView,"Synthetic memory"))
                    assertTrue(MemoryPhotos.previewEnabled(store.read()))
                }
                i.waitForIdleSync()
                fun scroll(v:View):ScrollView? {
                    if(v is ScrollView)return v
                    if(v is ViewGroup)for(n in 0 until v.childCount)scroll(v.getChildAt(n))?.let{return it}
                    return null
                }
                i.runOnMainSync {
                    val view=scroll(activity.window.decorView)!!
                    view.scrollTo(0,view.getChildAt(0).height)
                    val caption=find(activity.window.decorView,"Synthetic memory")!!
                    val visible=android.graphics.Rect()
                    assertTrue(caption.getGlobalVisibleRect(visible))
                    assertEquals(caption.height,visible.height())
                }
                i.waitForIdleSync()
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-memory.png")).use { it.readBytes() }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(before) }
    }
}