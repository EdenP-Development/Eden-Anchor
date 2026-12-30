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
        validateScheduleAndPlan(data)
    }

    // Older schedule/plan writers did not cap all text and collection sizes. Use generous
    // archive-safety bounds instead of the narrower starter-profile limits. Never truncate.
    private const val LEGACY_TEXT_LIMIT=1024*1024
    private const val COLLECTION_LIMIT=10000

    private fun validateScheduleAndPlan(data:JSONObject) {
        val tasks=array(data,"tasks",COLLECTION_LIMIT)
        val ids=mutableSetOf<String>()
        val medicationIds=mutableSetOf<String>()
        for(i in 0 until tasks.length()) {
            val o=row(tasks.opt(i))
            keys(o,setOf("id","title","kind","hour","minute"),setOf("followUps"))
            val id=string(o,"id",256,true)
            require(ids.add(id)) { "Duplicate scheduled task ID" }
            val kind=enumValue<TaskKind>(string(o,"kind",30,true))
            val title=string(o,"title",120,true)
            val hour=o.opt("hour")
            val minute=o.opt("minute")
            require(hour is Int && hour in 0..23 && minute is Int && minute in 0..59) { "Invalid scheduled time" }
            DailyTask(id,title,hour,minute,kind,bool(o,"followUps",true))
            if(kind==TaskKind.MEDICATION) medicationIds.add(id)
        }
        val medications=obj(data,"medicationDetails",COLLECTION_LIMIT)
        medications.keys().asSequence().forEach { id ->
            require(id in medicationIds) { "Invalid medication reference" }
            val o=row(medications.opt(id))
            keys(o,setOf("dose","directions"))
            val info=MedicationInformation(string(o,"dose",80),string(o,"directions",500))
            require(MedicationDetails.valid(info)) { "Invalid medication text" }
        }
        val plan=obj(data,"plan",SafetyField.entries.size+3)
        val fields=SafetyField.entries.map { it.key }.toSet()
        keys(plan,emptySet(),fields+setOf("contacts","supportPhone","people"))
        fields.forEach { key ->
            // warning/actions are also editable through the older uncapped plan editor.
            val max=if(key in setOf("warning","actions")) LEGACY_TEXT_LIMIT else SafetyPlan.MAX_LENGTH
            string(plan,key,max,optional=true)
        }
        string(plan,"contacts",LEGACY_TEXT_LIMIT,optional=true)
        val legacyPhone=string(plan,"supportPhone",32,optional=true)
        require(legacyPhone.isBlank() || legacyPhone.matches(Regex("[+0-9 ()-]{3,32}"))) { "Invalid legacy contact" }
        val people=array(plan,"people",COLLECTION_LIMIT)
        val personIds=mutableSetOf<String>()
        for(i in 0 until people.length()) {
            val o=row(people.opt(i))
            keys(o,setOf("id","name"),setOf("relationship","phone","situations","strengths","boundaries","availability"))
            require(personIds.add(string(o,"id",256,true))) { "Duplicate support person ID" }
            string(o,"name",LEGACY_TEXT_LIMIT,true)
            string(o,"relationship",LEGACY_TEXT_LIMIT,optional=true)
            val phone=string(o,"phone",32,optional=true)
            require(SupportPeople.validPhone(phone)) { "Invalid contact" }
            listOf("strengths","boundaries","availability").forEach { string(o,it,LEGACY_TEXT_LIMIT,optional=true) }
            val situations=array(o,"situations",SupportSituation.entries.size)
            val seen=mutableSetOf<SupportSituation>()
            for(n in 0 until situations.length()) {
                val raw=situations.opt(n)
                require(raw is String) { "Invalid support situation" }
                require(seen.add(enumValue<SupportSituation>(raw))) { "Duplicate support situation" }
            }
        }
    }
}
