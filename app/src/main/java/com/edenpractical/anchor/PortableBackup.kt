package com.edenpractical.anchor

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Versioned portable encryption envelope only. Never writes or restores the local store.
 * Caller must validate snapshot schema and obtain deliberate confirmation separately.
 * The caller owns and clears the passphrase and plaintext buffers.
 */
object PortableBackup {
    private val magic=byteArrayOf(69,65,66,75) // EABK
    private const val VERSION:Byte=1
    private const val SALT_SIZE=16
    private const val NONCE_SIZE=12
    private const val HEADER_SIZE=4+1+SALT_SIZE+NONCE_SIZE
    private const val TAG_SIZE=16
    private const val ROUNDS=600_000
    const val MAX_PLAINTEXT=32*1024*1024
    const val MAX_ARCHIVE=MAX_PLAINTEXT+HEADER_SIZE+TAG_SIZE
    private val random=SecureRandom()

    // V1 intentionally uses printable ASCII to avoid cross-provider Unicode normalization.
    private fun checkPassphrase(passphrase:CharArray) {
        require(passphrase.size in 16..256 && passphrase.all { it in ' '..'~' } &&
            passphrase.any { it!=' ' }) { "Invalid recovery passphrase format" }
    }
    private fun key(passphrase:CharArray,salt:ByteArray):SecretKeySpec {
        val spec=PBEKeySpec(passphrase,salt,ROUNDS,256)
        try {
            val bytes=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try { return SecretKeySpec(bytes,"AES") } finally { bytes.fill(0) }
        } finally { spec.clearPassword() }
    }
    fun seal(plaintext:ByteArray,passphrase:CharArray):ByteArray {
        require(plaintext.size in 1..MAX_PLAINTEXT) { "Invalid snapshot size" }
        checkPassphrase(passphrase)
        val salt=ByteArray(SALT_SIZE).also(random::nextBytes)
        val nonce=ByteArray(NONCE_SIZE).also(random::nextBytes)
        val header=magic+byteArrayOf(VERSION)+salt+nonce
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(passphrase,salt),GCMParameterSpec(128,nonce))
        cipher.updateAAD(header)
        return header+cipher.doFinal(plaintext)
    }
    fun open(archive:ByteArray,passphrase:CharArray):ByteArray {
        require(archive.size in (HEADER_SIZE+TAG_SIZE+1)..MAX_ARCHIVE) { "Invalid backup size" }
        require(archive.copyOfRange(0,4).contentEquals(magic) && archive[4]==VERSION) {
            "Unrecognized backup format"
        }
        checkPassphrase(passphrase)
        val header=archive.copyOfRange(0,HEADER_SIZE)
        val salt=header.copyOfRange(5,5+SALT_SIZE)
        val nonce=header.copyOfRange(5+SALT_SIZE,HEADER_SIZE)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(passphrase,salt),GCMParameterSpec(128,nonce))
        cipher.updateAAD(header)
        // No plaintext is returned before the GCM tag has been authenticated.
        return cipher.doFinal(archive,HEADER_SIZE,archive.size-HEADER_SIZE)
    }
}