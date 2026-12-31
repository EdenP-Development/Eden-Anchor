package com.edenpractical.anchor

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PersonalNameAndGuideTest {
    @Test fun optionalNameChangesOnlyInAppCopy() {
        val data=JSONObject().put("plan",JSONObject().put("warning","Synthetic"))
        assertNull(PreferredName.todayPrompt(data,false))
        PreferredName.write(data,"  Example  ")
        assertEquals("Example",PreferredName.read(data))
        assertTrue(PreferredName.todayPrompt(data,true)!!.startsWith("Hey Example,"))
        assertTrue(PreferredName.todayPrompt(data,false)!!.startsWith("Hey Example,"))
        assertFalse(PreferredName.valid("x".repeat(33)))
        assertFalse(PreferredName.valid("First\nSecond"))
        assertFalse(PreferredName.valid("A\u202EB"))
        PreferredName.write(data,"")
        assertNull(PreferredName.read(data))
        assertEquals("Synthetic",data.getJSONObject("plan").getString("warning"))
    }
    @Test fun guideSharesExactBundledPdfOnly() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val before=PrivateStore(ctx).read().toString()
        val uri=GuideShare.prepare(ctx)
        val raw=ctx.resources.openRawResource(R.raw.eden_anchor_guide).use { it.readBytes() }
        val got=ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        assertArrayEquals(raw,got)
        assertEquals("%PDF",got.copyOfRange(0,4).toString(Charsets.US_ASCII))
        val intent=GuideShare.intent(ctx,uri)
        assertEquals("application/pdf",intent.type)
        assertEquals(Intent.ACTION_SEND,intent.action)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0)
        assertEquals(0,intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val reader=GuideShare.viewIntent(ctx,uri)
        assertEquals(Intent.ACTION_VIEW,reader.action)
        assertEquals("application/pdf",reader.type)
        assertEquals(uri,reader.data)
        assertEquals(uri,reader.clipData!!.getItemAt(0).uri)
        assertTrue(reader.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0)
        assertEquals(0,reader.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val other=Uri.parse("content://"+ctx.packageName+".guide-share/anchor_guide/other.pdf")
        assertFalse(GuideShare.allowed(ctx,other))
        assertThrows(IllegalArgumentException::class.java) { GuideShare.viewIntent(ctx,other) }
        assertThrows(java.io.FileNotFoundException::class.java) { ctx.contentResolver.openFileDescriptor(uri,"w")?.close() }
        assertEquals(before,PrivateStore(ctx).read().toString())
    }
}