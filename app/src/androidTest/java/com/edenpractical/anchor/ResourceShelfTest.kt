package com.edenpractical.anchor

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ResourceShelfTest {
    @Test fun localShelfRoundTripAndLinkSafety() {
        val data=JSONObject().put("unrelated","synthetic")
        val book=SavedResource("one",ResourceKind.BOOK,"Example book",note="Example author")
        val site=SavedResource("two",ResourceKind.ARTICLE,"Example article","https://example.invalid/read",favorite=true)
        assertTrue(ResourceShelf.read(data).isEmpty())
        ResourceShelf.write(data,book);ResourceShelf.write(data,site)
        val copy=JSONObject(data.toString())
        assertEquals(listOf(book,site),ResourceShelf.read(copy))
        assertEquals("example.invalid",ResourceShelf.webUri(site.url)?.host)
        for(url in listOf("http://example.invalid","javascript:alert(1)","intent://example.invalid","file:///etc/passwd",
            "https://name@example.invalid","https:///nohost","https://example.invalid/space here"))
            assertNull(ResourceShelf.webUri(url))
        assertFalse(ResourceShelf.valid(site.copy(url="file:///invalid")))
        ResourceShelf.write(copy,book.copy(favorite=true));ResourceShelf.remove(copy,"two")
        assertEquals(listOf(book.copy(favorite=true)),ResourceShelf.read(copy))
        assertEquals("synthetic",copy.getString("unrelated"))
    }
    @Test fun navigatesToResourcesAndFavoritesWithoutRecordChanges() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        val fixture=JSONObject()
        ResourceShelf.write(fixture,SavedResource("example",ResourceKind.BOOK,"Example book",note="Synthetic example",favorite=true))
        ResourceShelf.write(fixture,SavedResource("another",ResourceKind.TOOL,"Example worksheet"))
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java).putExtra("anchor_tab","Plan").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String):Button? {
                if(v is Button&&v.text.toString()==label)return v
                if(v is ViewGroup) for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
                return null
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    find(activity.window.decorView,"My resources")!!.performClick()
                    assertNotNull(find(activity.window.decorView,"+ Save a resource"))
                    assertNotNull(find(activity.window.decorView,"Show favorites"))
                }
                i.waitForIdleSync()
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-resources.png")).use { it.readBytes() }
                i.runOnMainSync {
                    find(activity.window.decorView,"Show favorites")!!.performClick()
                    assertNotNull(find(activity.window.decorView,"Show everything"))
                    assertNotNull(find(activity.window.decorView,"Open resource"))
                    assertEquals(fixture.toString(),store.read().toString())
                }
            } finally {i.runOnMainSync{activity.finish()}}
        } finally {store.write(prior)}
    }
}
