package com.edenpractical.anchor

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class PrivateStore private constructor(context: Context, fileName:String, private val alias:String) {
    constructor(context:Context):this(context,"anchor-v1.enc","eden-anchor-records-v1")
    private val file = AtomicFile(File(context.noBackupFilesDir,fileName))
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null)
        if (existing is SecretKey) return existing
        check(create) { "Record key unavailable" }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return generator.generateKey()
    }
    fun read(): JSONObject {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return JSONObject()
        val bytes = file.readFully()
        require(bytes.size >= 29 && bytes[0].toInt() == 1)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes.copyOfRange(1,13)))
        return JSONObject(cipher.doFinal(bytes.copyOfRange(13, bytes.size)).toString(Charsets.UTF_8))
    }
    fun write(data: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        require(cipher.iv.size == 12)
        val bytes = byteArrayOf(1) + cipher.iv + cipher.doFinal(data.toString().toByteArray(Charsets.UTF_8))
        val output = file.startWrite()
        try { output.write(bytes); file.finishWrite(output) } catch (e: Exception) { file.failWrite(output); throw e }
    }
    companion object {
        internal fun circleStore(context:Context)=PrivateStore(context,"anchor-circle-local-v1.enc","eden-anchor-circle-local-v1")
        internal fun quickNoteStore(context:Context)=PrivateStore(context,"anchor-quick-notes-v1.enc","eden-anchor-quick-notes-v1")
        internal fun journalDraftStore(context:Context)=PrivateStore(context,"anchor-journal-draft-v1.enc","eden-anchor-journal-draft-v1")
        fun tasks(data: JSONObject): List<DailyTask> {
            val array = data.optJSONArray("tasks") ?: JSONArray()
            return (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                DailyTask(o.getString("id"), o.getString("title"), o.getInt("hour"), o.getInt("minute"), TaskKind.valueOf(o.getString("kind")), o.optBoolean("followUps",false),readDays(o))
            }
        }
        internal fun readDays(o:JSONObject):Set<DayOfWeek> {
            if(!o.has("days"))return DailyTask.ALL_DAYS
            val a=o.getJSONArray("days")
            require(a.length() in 1..7)
            val days=(0 until a.length()).map { DayOfWeek.valueOf(a.getString(it)) }
            require(days.distinct().size==days.size)
            return days.toSet()
        }
        fun putTasks(data: JSONObject, tasks: List<DailyTask>) {
            data.put("tasks", JSONArray().apply { tasks.forEach { t ->
                put(JSONObject().put("id",t.id).put("title",t.title).put("hour",t.hour).put("minute",t.minute).put("kind",t.kind.name).put("followUps",t.followUps).apply { if(t.days!=DailyTask.ALL_DAYS)put("days",JSONArray(t.days.sortedBy { it.value }.map { it.name })) })
            } })
        }
    }
}
