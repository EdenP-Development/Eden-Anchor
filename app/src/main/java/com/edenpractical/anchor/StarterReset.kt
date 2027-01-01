package com.edenpractical.anchor

import org.json.JSONArray
import org.json.JSONObject

/** Clear only an unused starter setup. Does not erase history, active schedules or device permissions. */
internal object StarterReset {
    private val setup=setOf("preferredName","plan","personalAnchors","resourceShelf",
        "customNotebooks","starterDrafts","starterPrompts","personalAnchorPreview")
    private val protectedArrays=setOf("tasks","responseLog","checkIns","journalEntries","memoryPhotos")
    private val protectedObjects=setOf("responses","photos","medicationDetails","appointmentNotebook",
        "accountability","nfcBindings","focusTasks",ConnectionReminderStore.KEY)
    fun hasSetup(data:JSONObject)=setup.any(data::has)
    fun canReset(data:JSONObject):Boolean {
        if(runCatching { PortableRecordInventory.inspect(data) }.isFailure)return false
        return protectedArrays.all { key ->
            !data.has(key) || (data.opt(key) as? JSONArray)?.length()==0
        } && protectedObjects.all { key ->
            !data.has(key) || (data.opt(key) as? JSONObject)?.length()==0
        }
    }
    /** Caller owns the copy and must explicitly confirm before atomic persistence. */
    fun reset(data:JSONObject) {
        require(canReset(data)) { "Reset is not available after recording or scheduling" }
        setup.forEach { data.remove(it) }
    }
}
