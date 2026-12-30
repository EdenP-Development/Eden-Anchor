package com.edenpractical.anchor

import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDate

/** A convenience association, not authentication or proof of medication ingestion. */
object NfcBindings {
    private val hex=Regex("[0-9a-f]{64}")
    fun fingerprint(id:ByteArray?):String? {
        if(id==null || id.isEmpty() || id.size>32)return null
        return MessageDigest.getInstance("SHA-256").digest(id).joinToString("") {
            (it.toInt() and 255).toString(16).padStart(2,'0')
        }
    }
    fun read(data:JSONObject,taskId:String):String? =
        data.optJSONObject("nfcBindings")?.optString(taskId)?.takeIf { hex.matches(it) }
    fun bind(data:JSONObject,taskId:String,fingerprint:String) {
        require(hex.matches(fingerprint))
        require(PrivateStore.tasks(data).any { it.id==taskId && it.kind!=TaskKind.CHECK_IN })
        val bindings=data.optJSONObject("nfcBindings") ?: JSONObject().also { data.put("nfcBindings",it) }
        bindings.put(taskId,fingerprint)
    }
    fun remove(data:JSONObject,taskId:String) { data.optJSONObject("nfcBindings")?.remove(taskId) }
    fun matches(data:JSONObject,taskId:String,scanned:String?):Boolean =
        scanned!=null && read(data,taskId)==scanned
    fun canAssist(data:JSONObject,task:DailyTask,day:LocalDate,today:LocalDate,scanned:String?):Boolean =
        day==today && task.kind!=TaskKind.CHECK_IN &&
            PrivateStore.tasks(data).any { it.id==task.id && it.kind==task.kind && it.occursOn(day) } &&
            matches(data,task.id,scanned)
}
