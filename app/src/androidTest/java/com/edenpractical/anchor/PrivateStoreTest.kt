package com.edenpractical.anchor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.json.JSONObject
@RunWith(AndroidJUnit4::class)
class PrivateStoreTest {
    @Test fun encryptedRoundTrip() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val store=PrivateStore(context)
        val original=store.read()
        try {
            store.write(JSONObject().put("fixture","SYNTHETIC-anchor-test"))
            assertEquals("SYNTHETIC-anchor-test",PrivateStore(context).read().getString("fixture"))
            val raw=java.io.File(context.noBackupFilesDir,"anchor-v1.enc").readBytes()
            assertFalse(String(raw,Charsets.UTF_8).contains("SYNTHETIC-anchor-test"))
        } finally {store.write(original)}
    }
}
