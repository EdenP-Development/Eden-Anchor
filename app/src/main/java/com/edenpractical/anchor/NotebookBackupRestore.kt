package com.edenpractical.anchor

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Recovery preparation only. No local writes, external actions or alarm scheduling. */
internal object NotebookBackupRestore {
    const val REVIEW_KEY="restoredRemindersPending"

    /** Only a fresh notebook (optionally with the setup guide viewed) may be replaced. */
    fun canRestore(local:JSONObject):Boolean = local.keys().asSequence().all {
        it=="guideSeen" && local.opt(it) is Boolean
    }

    /** Fail closed for any present value except explicit false. */
    fun remindersPaused(local:JSONObject):Boolean =
        local.has(REVIEW_KEY) && local.opt(REVIEW_KEY)!=false

    class Opened internal constructor(private val records:JSONObject) {
        val tasks=PrivateStore.tasks(records).size
        val appointmentReminders=AppointmentNotebook.read(records).count { it.status==AppointmentStatus.PLANNED&&it.remindMinutes!=null }
        val medicationTasks=PrivateStore.tasks(records).count { it.kind==TaskKind.MEDICATION }
        val journalEntries=records.optJSONArray("journalEntries")?.length() ?: 0
        val checkIns=records.optJSONArray("checkIns")?.length() ?: 0
        val responses=records.optJSONObject("responses")?.length() ?: 0
        val memories=records.optJSONArray("memoryPhotos")?.length() ?: 0
        val photos=records.optJSONObject("photos")?.length() ?: 0
        val hasRecords=records.length()>0

        /** Called only on explicit confirmation against a newly read local store. */
        fun replacement(local:JSONObject):JSONObject {
            require(canRestore(local)) { "Existing notebook cannot be replaced" }
            require(hasRecords) { "No records in copy" }
            val copy=JSONObject(records.toString())
            if(local.has("guideSeen"))copy.put("guideSeen",local.getBoolean("guideSeen"))
            if(tasks>0||appointmentReminders>0)copy.put(REVIEW_KEY,true)
            return copy
        }
    }

    /** The source may be untrusted; validate bounds and authenticate before returning a preview. */
    fun open(passphrase:CharArray,source:()->InputStream):Opened {
        var archive:ByteArray?=null
        try {
            require(NotebookBackupExport.valid(passphrase))
            val output=ByteArrayOutputStream()
            val buffer=ByteArray(8192)
            try {
                source().use { input ->
                    var total=0
                    while(true) {
                        val count=input.read(buffer,0,minOf(buffer.size,PortableBackup.MAX_ARCHIVE-total+1))
                        if(count<0)break
                        require(count>0 && total+count<=PortableBackup.MAX_ARCHIVE) { "Invalid backup size" }
                        output.write(buffer,0,count);total+=count
                    }
                }
            } finally { buffer.fill(0) }
            archive=output.toByteArray()
            return Opened(PortableSnapshot.open(archive,passphrase))
        } finally {
            archive?.fill(0);passphrase.fill('\u0000')
        }
    }
}
