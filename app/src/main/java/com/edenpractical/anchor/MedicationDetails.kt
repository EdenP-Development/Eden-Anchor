package com.edenpractical.anchor

import org.json.JSONObject

/** Optional user-entered prescription text attached to an active medication reminder.
 * No dose calculation, medication advice, adherence inference or external sharing. */
data class MedicationInformation(val dose:String="",val directions:String="")
object MedicationDetails {
    private const val KEY="medicationDetails"
    fun valid(info:MedicationInformation)=info.dose.length<=80 && info.directions.length<=500
    fun read(data:JSONObject,taskId:String):MedicationInformation {
        val row=data.optJSONObject(KEY)?.optJSONObject(taskId) ?: return MedicationInformation()
        return MedicationInformation(row.optString("dose"),row.optString("directions"))
    }
    fun write(data:JSONObject,taskId:String,info:MedicationInformation) {
        require(valid(info) && PrivateStore.tasks(data).any { it.id==taskId && it.kind==TaskKind.MEDICATION })
        if(info.dose.isBlank()&&info.directions.isBlank()) { remove(data,taskId);return }
        val rows=data.optJSONObject(KEY)?:JSONObject().also { data.put(KEY,it) }
        rows.put(taskId,JSONObject().put("dose",info.dose.trim()).put("directions",info.directions.trim()))
    }
    fun remove(data:JSONObject,taskId:String) { data.optJSONObject(KEY)?.remove(taskId) }
}
