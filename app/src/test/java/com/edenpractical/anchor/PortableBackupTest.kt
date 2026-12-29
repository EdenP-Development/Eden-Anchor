package com.edenpractical.anchor

import java.util.Base64
import javax.crypto.AEADBadTagException
import org.junit.Assert.*
import org.junit.Test

class PortableBackupTest {
    private fun phrase()="fixture only phrase 1234".toCharArray()
    private val payload="""{"fixture":"synthetic"}""".toByteArray()
    @Test fun independentlyGeneratedV1VectorDecodes() {
        val vector=Base64.getDecoder().decode("RUFCSwEAAQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobelDPCidMlcpXVkuL60d+row0HjmQtFX2gjxjdY9n+LueWumMz5FA")
        assertArrayEquals(payload,PortableBackup.open(vector,phrase()))
    }
    @Test fun freshExportsAreIndependentAndRoundTrip() {
        val first=PortableBackup.seal(payload,phrase())
        val second=PortableBackup.seal(payload,phrase())
        assertFalse(first.contentEquals(second))
        assertFalse(first.copyOfRange(5,21).contentEquals(second.copyOfRange(5,21)))
        assertFalse(first.copyOfRange(21,33).contentEquals(second.copyOfRange(21,33)))
        assertArrayEquals(payload,PortableBackup.open(first,phrase()))
        assertArrayEquals(payload,PortableBackup.open(second,phrase()))
    }
    @Test fun wrongPassphraseAndAlteredCiphertextAreRejected() {
        val archive=PortableBackup.seal(payload,phrase())
        assertThrows(AEADBadTagException::class.java) { PortableBackup.open(archive,"wrong fixture phrase 4321".toCharArray()) }
        val tampered=archive.clone().apply { this[lastIndex]=(this[lastIndex].toInt() xor 1).toByte() }
        assertThrows(AEADBadTagException::class.java) { PortableBackup.open(tampered,phrase()) }
    }
    @Test fun alteredHeaderIsRejected() {
        val archive=PortableBackup.seal(payload,phrase())
        val unknown=archive.clone().apply { this[4]=2 }
        assertThrows(IllegalArgumentException::class.java) { PortableBackup.open(unknown,phrase()) }
        val changedSalt=archive.clone().apply { this[5]=(this[5].toInt() xor 1).toByte() }
        assertThrows(AEADBadTagException::class.java) { PortableBackup.open(changedSalt,phrase()) }
    }
    @Test fun sizeAndPassphraseBoundariesFailBeforeDerivation() {
        assertThrows(IllegalArgumentException::class.java) { PortableBackup.open(ByteArray(48),phrase()) }
        assertThrows(IllegalArgumentException::class.java) { PortableBackup.open(ByteArray(PortableBackup.MAX_ARCHIVE+1),phrase()) }
        assertThrows(IllegalArgumentException::class.java) { PortableBackup.seal(ByteArray(0),phrase()) }
        assertThrows(IllegalArgumentException::class.java) { PortableBackup.seal(payload,"short".toCharArray()) }
        assertThrows(IllegalArgumentException::class.java) { PortableBackup.seal(payload,"                ".toCharArray()) }
        assertThrows(IllegalArgumentException::class.java) { PortableBackup.seal(payload,"fixture with ö 12345678".toCharArray()) }
    }
}