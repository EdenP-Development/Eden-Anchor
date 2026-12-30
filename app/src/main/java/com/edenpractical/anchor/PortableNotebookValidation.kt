package com.edenpractical.anchor

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime

/**
 * Internal validation of selected portable nested sections. No mutation, migration,
 * archive parsing, reminder scheduling or restore. Validate the remaining sections
 * separately before connecting any recovery UI.
 */
internal object PortableNotebookValidation {
    private fun keys(o:JSONObject, required:Set<String>, optional:Set<String> = emptySet()) {
        require(required.all(o::has) && o.keys().asSequence().all { it in required || it in optional }) {
            "Unexpected record fields"
        }
    }
    private fun string(o:JSONObject,key:String,max:Int,nonBlank:Boolean=false,optional:Boolean=false):String {
        if(optional && !o.has(key)) return ""
        val v=o.opt(key)
        require(v is String && v.length<=max && (!nonBlank || v.isNotBlank())) { "Invalid record text" }
        return v
    }
    private fun bool(o:JSONObject,key:String,optional:Boolean=false):Boolean {
        if(optional && !o.has(key)) return false
        val v=o.opt(key)
        require(v is Boolean) { "Invalid record flag" }
        return v
    }
    private fun array(data:JSONObject,key:String,max:Int):JSONArray {
        if(!data.has(key))return JSONArray()
        val a=data.opt(key)
        require(a is JSONArray && a.length()<=max) { "Invalid record collection" }
        return a
    }
    private fun obj(data:JSONObject,key:String,max:Int):JSONObject {
        if(!data.has(key))return JSONObject()
        val o=data.opt(key)
        require(o is JSONObject && o.length()<=max) { "Invalid record collection" }
        return o
    }
    private fun row(value:Any?):JSONObject {
        require(value is JSONObject) { "Invalid record row" }
        return value
    }
    private inline fun <reified T:Enum<T>> enumValue(raw:String):T =
        enumValues<T>().firstOrNull { it.name==raw } ?: throw IllegalArgumentException("Invalid record category")

    fun validate(data:JSONObject) {
        val notebooks=array(data,"customNotebooks",CustomNotebooks.LIMIT)
        val ids=mutableSetOf<String>()
        val names=mutableListOf<String>()
        for(i in 0 until notebooks.length()) {
            val o=row(notebooks.opt(i))
            keys(o,setOf("id","name"))
            val n=CustomNotebook(string(o,"id",80,true),string(o,"name",CustomNotebooks.MAX_NAME,true))
            require(CustomNotebooks.valid(n) && ids.add(n.id) && names.none { it.equals(n.name,true) } &&
                NotebookKind.entries.none { it.label.equals(n.name,true) }) { "Duplicate or invalid notebook" }
            names.add(n.name)
        }
        val journals=array(data,"journalEntries",JournalEntries.MAX_ENTRIES)
        val entryIds=mutableSetOf<String>()
        for(i in 0 until journals.length()) {
            val o=row(journals.opt(i))
            keys(o,setOf("id","kind","body","created"),setOf("title","writeOnPaper","notebookId"))
            val created=runCatching { Instant.parse(string(o,"created",64,true)) }.getOrNull()
                ?: throw IllegalArgumentException("Invalid journal date")
            val entry=JournalEntry(string(o,"id",80,true),enumValue<NotebookKind>(string(o,"kind",30,true)),
                string(o,"title",JournalEntries.MAX_TITLE,optional=true),string(o,"body",JournalEntries.MAX_BODY,true),
                created,bool(o,"writeOnPaper",true),string(o,"notebookId",80,optional=true))
            require(JournalEntries.valid(entry) && entryIds.add(entry.id) &&
                (entry.notebookId.isEmpty() || entry.notebookId in ids)) { "Invalid journal association" }
        }
        val prompts=obj(data,"starterPrompts",StarterPrompts.LIMIT)
        prompts.keys().asSequence().forEach { id ->
            require(id.isNotBlank() && id.length<=80) { "Invalid writing idea ID" }
            val o=row(prompts.opt(id))
            keys(o,setOf("kind","title","prompt"),setOf("notebookId"))
            val kind=enumValue<NotebookKind>(string(o,"kind",30,true))
            string(o,"title",JournalEntries.MAX_TITLE,true)
            string(o,"prompt",2000,true)
            val notebookId=string(o,"notebookId",80,optional=true)
            require(notebookId.isEmpty() || (kind==NotebookKind.OTHER && notebookId in ids)) { "Invalid writing idea association" }
        }
        val appointments=obj(data,"appointmentNotebook",AppointmentNotebook.LIMIT)
        appointments.keys().asSequence().forEach { id ->
            require(id.isNotBlank() && id.length<=80) { "Invalid appointment ID" }
            val o=row(appointments.opt(id))
            keys(o,setOf("title","kind","whenLocal","status"),setOf("place","note"))
            val whenLocal=runCatching { LocalDateTime.parse(string(o,"whenLocal",64,true)) }.getOrNull()
                ?: throw IllegalArgumentException("Invalid appointment date")
            val item=NotebookAppointment(id,string(o,"title",120,true),enumValue<AppointmentKind>(string(o,"kind",30,true)),
                whenLocal,string(o,"place",300,optional=true),string(o,"note",2000,optional=true),
                enumValue<AppointmentStatus>(string(o,"status",30,true)))
            require(AppointmentNotebook.valid(item)) { "Invalid appointment record" }
        }
        val drafts=obj(data,"starterDrafts",StarterDrafts.LIMIT)
        drafts.keys().asSequence().forEach { id ->
            require(id.matches(Regex("[a-zA-Z0-9_-]{1,48}"))) { "Invalid starter suggestion ID" }
            val o=row(drafts.opt(id))
            keys(o,setOf("kind","title"),setOf("dose","directions","hour","minute"))
            val kind=enumValue<TaskKind>(string(o,"kind",30,true))
            string(o,"title",120,true)
            val dose=string(o,"dose",80,optional=true)
            val directions=string(o,"directions",500,optional=true)
            require(kind==TaskKind.MEDICATION || (dose.isBlank() && directions.isBlank())) { "Invalid starter suggestion" }
            require(o.has("hour")==o.has("minute")) { "Incomplete suggested time" }
            if(o.has("hour")) {
                val hour=o.opt("hour")
                val minute=o.opt("minute")
                require(kind!=TaskKind.MEDICATION && hour is Int && hour in 0..23 && minute is Int && minute in 0..59) {
                    "Invalid suggested time"
                }
            }
        }
    }
}
