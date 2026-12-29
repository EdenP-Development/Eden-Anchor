package com.edenpractical.anchor

import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PortableBackupProviderTest {
    @Test fun androidProviderInteroperatesWithoutWritingRecords() {
        val phrase="fixture only phrase 1234".toCharArray()
        val vector=Base64.decode("RUFCSwEAAQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobelDPCidMlcpXVkuL60d+row0HjmQtFX2gjxjdY9n+LueWumMz5FA",Base64.DEFAULT)
        val expected="""{"fixture":"synthetic"}""".toByteArray()
        try {
            assertArrayEquals(expected,PortableBackup.open(vector,phrase))
            val backup=PortableBackup.seal(expected,phrase)
            assertArrayEquals(expected,PortableBackup.open(backup,phrase))
        } finally { phrase.fill('\u0000'); expected.fill(0) }
    }
}