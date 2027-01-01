package com.edenpractical.anchor

import org.json.JSONArray
import org.json.JSONObject

/**
 * Internal inventory checkpoint only. Classifies trusted local-store roots into portable
 * records and settings that must be set up again. Not an archive reader, exporter or
 * restore operation. Nested record validation is a separate gate before any file I/O.
 */
internal object PortableRecordInventory {
    private val arrays = setOf("tasks", "responseLog", "checkIns", "journalEntries",
        "resourceShelf", "personalAnchors", "memoryPhotos", "customNotebooks")
    private val objects = setOf("responses", "photos", "plan", "medicationDetails",
        "appointmentNotebook", "starterDrafts", "starterPrompts")
    private val strings = setOf("preferredName", "reminderTone")
    private val booleans = setOf("showConsistency")
    val portable: Set<String> get() = arrays + objects + strings + booleans
    val setupAgain: Set<String> get() = setOf("accountability", "nfcBindings",
        "focusEnabled", "focusTasks", "focusPauseUntil", "balanceSelectedApps",
        "memoryPhotoPreview", "personalAnchorPreview", "widgetShowProgress", "guideSeen", ConnectionReminderStore.KEY, NotebookBackupRestore.REVIEW_KEY)

    data class Inventory(val recordKeys:Set<String>, val setupKeys:Set<String>)

    /** Never coerce or silently ignore an unrecognized root, including future features. */
    fun inspect(local:JSONObject):Inventory {
        val present=local.keys().asSequence().toSet()
        require(present.all { it in portable || it in setupAgain }) {
            "Record format needs a backup inventory update"
        }
        val records=present.intersect(portable)
        records.forEach { key ->
            val value=local.get(key)
            require(when(key) {
                in arrays -> value is JSONArray
                in objects -> value is JSONObject
                in strings -> value is String
                in booleans -> value is Boolean
                else -> false
            }) { "Unexpected record type" }
            when(key) {
                "preferredName" -> require(PreferredName.valid(value as String))
                "reminderTone" -> require(ReminderTone.entries.any { it.name==value })
                else -> Unit
            }
        }
        return Inventory(records,present.intersect(setupAgain))
    }
}
