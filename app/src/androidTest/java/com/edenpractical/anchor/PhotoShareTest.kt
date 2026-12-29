package com.edenpractical.anchor

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException

@RunWith(AndroidJUnit4::class)
class PhotoShareTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private fun fixture():Pair<JSONObject,String> {
        val bitmap=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(38,100,86))
        val bytes=try { PhotoRecords.prepare(bitmap)!! } finally { bitmap.recycle() }
        val data=JSONObject().put("notes","Example private note")
        return data to PhotoRecords.add(data,bytes)
    }
    @Test fun chosenThumbnailHasReadOnlyContentUriAndNoRecordMetadata() {
        val (data,id)=fixture()
        PhotoShare.cleanup(context,all=true)
        try {
            val uri=PhotoShare.prepare(context,data,id)
            assertEquals("content",uri.scheme)
            assertEquals(context.packageName+".photo-share",uri.authority)
            assertFalse(uri.toString().contains(id))
            val intent=PhotoShare.intent(context,uri)
            assertEquals(Intent.ACTION_SEND,intent.action)
            assertEquals("image/jpeg",intent.type)
            assertEquals(uri,intent.clipData!!.getItemAt(0).uri)
            assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(0,intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            assertFalse(intent.hasExtra(Intent.EXTRA_TEXT))
            val actual=context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertArrayEquals(PhotoRecords.readBytes(data,id),actual)
            try { context.contentResolver.openFileDescriptor(uri,"rw")?.close();fail("Write access allowed") }
            catch (_:FileNotFoundException) {}
            val provider=context.packageManager.resolveContentProvider(uri.authority!!,0)!!
            assertFalse(provider.exported);assertTrue(provider.grantUriPermissions)
        } finally { PhotoShare.cleanup(context,all=true) }
    }
    @Test fun expiredAndWrongPathUrisCannotOpen() {
        val (data,id)=fixture()
        PhotoShare.cleanup(context,all=true)
        try {
            val uri=PhotoShare.prepare(context,data,id)
            val file=PhotoShare.currentFile(context,uri)!!
            assertTrue(file.setLastModified(System.currentTimeMillis()-PhotoShare.TTL_MS-2000))
            assertNull(PhotoShare.currentFile(context,uri))
            try { context.contentResolver.openInputStream(uri)?.close();fail("Expired photo opened") }
            catch (_:FileNotFoundException) {}
            assertNull(PhotoShare.currentFile(context,Uri.parse("content://"+uri.authority+"/other/"+file.name)))
            PhotoShare.cleanup(context)
            assertFalse(file.exists())
            assertTrue(PhotoRecords.exists(data,id))
        } finally { PhotoShare.cleanup(context,all=true) }
    }
    @Test fun clearingExportsDoesNotDeleteOriginalOrUnrelatedCache() {
        val (data,id)=fixture()
        PhotoShare.cleanup(context,all=true)
        val unrelated=File.createTempFile("anchor-unrelated-", ".txt",context.cacheDir)
        try {
            val uri=PhotoShare.prepare(context,data,id)
            assertNotNull(PhotoShare.currentFile(context,uri))
            PhotoShare.cleanup(context,all=true)
            assertNull(PhotoShare.currentFile(context,uri))
            assertTrue(unrelated.exists())
            assertNotNull(PhotoRecords.readBytes(data,id))
            assertEquals("Example private note",data.getString("notes"))
        } finally { unrelated.delete();PhotoShare.cleanup(context,all=true) }
    }
}
