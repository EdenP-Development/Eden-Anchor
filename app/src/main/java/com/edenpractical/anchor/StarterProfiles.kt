package com.edenpractical.anchor

import org.json.JSONTokener
import org.json.JSONObject
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.DayOfWeek
import org.json.JSONArray

enum class StarterSection { NAME, PLAN, PEOPLE, ANCHORS, TASKS, RESOURCES, JOURNAL }
data class StarterTask(val id:String,val kind:TaskKind,val title:String,val dose:String="",val directions:String="",val hour:Int?=null,val minute:Int?=null,val days:Set<DayOfWeek> = DailyTask.ALL_DAYS)
data class StarterPerson(val id:String,val name:String,val relationship:String,val situations:Set<SupportSituation> = emptySet(),val strengths:String="",val boundaries:String="",val availability:String="")
data class StarterAnchor(val id:String,val kind:AnchorKind,val title:String,val body:String)
data class StarterProfile(val name:String,val plan:Map<SafetyField,String>,val people:List<StarterPerson>,
    val anchors:List<StarterAnchor>,val tasks:List<StarterTask>,val resources:List<SavedResource> = emptyList(),val prompts:List<StarterPrompt> = emptyList(),val notebooks:List<CustomNotebook> = emptyList())

data class StarterPrompt(val id:String,val kind:NotebookKind,val title:String,val prompt:String,val notebookId:String="",val reference:Boolean=false)
object StarterPrompts {
    private const val KEY="starterPrompts"
    const val LIMIT=40
    fun read(data:JSONObject):List<StarterPrompt> {
        val rows=data.optJSONObject(KEY)?:return emptyList()
        return rows.keys().asSequence().take(LIMIT).mapNotNull { id ->
            runCatching { val o=rows.getJSONObject(id)
                StarterPrompt(id,NotebookKind.valueOf(o.getString("kind")),o.getString("title"),o.getString("prompt"),o.optString("notebookId"),if(o.has("reference"))o.get("reference") as Boolean else false)
            }.getOrNull()
        }.toList()
    }
    fun add(data:JSONObject,p:StarterPrompt) {
        val rows=data.optJSONObject(KEY)?:JSONObject().also { data.put(KEY,it) }
        if(rows.has(p.id)||rows.length()>=LIMIT||read(data).any { it.title.equals(p.title,true) })return
        rows.put(p.id,JSONObject().put("kind",p.kind.name).put("title",p.title).put("prompt",p.prompt).put("notebookId",p.notebookId).apply { if(p.reference)put("reference",true) })
    }
    fun update(data:JSONObject,p:StarterPrompt) {
        val rows=data.optJSONObject(KEY)?:return
        if(rows.has(p.id)) rows.put(p.id,JSONObject().put("kind",p.kind.name).put("title",p.title).put("prompt",p.prompt).put("notebookId",p.notebookId).apply { if(p.reference)put("reference",true) })
    }
    fun searchReferences(pages:List<StarterPrompt>,notebooks:List<CustomNotebook>,query:String):List<StarterPrompt> {
        val words=query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val names=notebooks.associate { it.id to it.name }
        return pages.filter { p ->
            p.reference&&words.all { word->listOf(p.title,p.prompt,names[p.notebookId]?:p.kind.label).any { it.contains(word,true) } }
        }
    }
    fun remove(data:JSONObject,id:String) { data.optJSONObject(KEY)?.remove(id) }
}

object StarterDrafts {
    private const val KEY="starterDrafts"
    const val LIMIT=40
    fun read(data:JSONObject):List<StarterTask> {
        val rows=data.optJSONObject(KEY)?:return emptyList()
        return rows.keys().asSequence().take(LIMIT).mapNotNull { id ->
            runCatching {
                val o=rows.getJSONObject(id)
                StarterTask(id,TaskKind.valueOf(o.getString("kind")),o.getString("title"),o.optString("dose"),o.optString("directions"),if(o.has("hour")) o.getInt("hour") else null,if(o.has("minute")) o.getInt("minute") else null,PrivateStore.readDays(o))
            }.getOrNull()
        }.toList()
    }
    private fun overlaps(kind:TaskKind,title:String,days:Set<DayOfWeek>,draft:StarterTask)=
        kind==draft.kind && title.equals(draft.title,true) && days.any { it in draft.days }
    fun add(data:JSONObject,draft:StarterTask) {
        require(draft.days.isNotEmpty() && (draft.days==DailyTask.ALL_DAYS || (draft.hour!=null && draft.minute!=null && draft.kind!=TaskKind.MEDICATION)))
        if(PrivateStore.tasks(data).any { overlaps(it.kind,it.title,it.days,draft) })return
        val rows=data.optJSONObject(KEY)?:JSONObject().also { data.put(KEY,it) }
        if(rows.has(draft.id)||rows.length()>=LIMIT||read(data).any { overlaps(it.kind,it.title,it.days,draft) })return
        rows.put(draft.id,JSONObject().put("kind",draft.kind.name).put("title",draft.title)
            .put("dose",draft.dose).put("directions",draft.directions).apply { if(draft.hour!=null && draft.minute!=null) { put("hour",draft.hour);put("minute",draft.minute) };if(draft.days!=DailyTask.ALL_DAYS)put("days",JSONArray(draft.days.sortedBy { it.value }.map { it.name })) })
    }
    fun eligibleRoutines(data:JSONObject):List<StarterTask> {
        val existing=PrivateStore.tasks(data)
        return read(data).filter { d ->
            d.kind in listOf(TaskKind.ROUTINE,TaskKind.CHECK_IN) && d.hour!=null && d.minute!=null &&
                d.hour in 0..23 && d.minute in 0..59 && d.title.isNotBlank() && d.title.length<=120 &&
                d.dose.isBlank() && d.directions.isBlank() &&
                d.days.isNotEmpty() && existing.none { overlaps(it.kind,it.title,it.days,d) }
        }.sortedWith(compareBy({it.hour},{it.minute},{it.title}))
    }
    /** Caller has explicitly confirmed these routine times. Never activates medication, sharing or follow-ups. */
    fun activateRoutines(data:JSONObject,selected:Set<String>):List<DailyTask> {
        val existing=PrivateStore.tasks(data)
        val additions=mutableListOf<DailyTask>()
        eligibleRoutines(data).filter { it.id in selected }.forEach { d ->
            if((existing+additions).none { overlaps(it.kind,it.title,it.days,d) }) {
                additions.add(DailyTask(java.util.UUID.randomUUID().toString(),d.title,d.hour!!,d.minute!!,d.kind,false,d.days))
                remove(data,d.id)
            }
        }
        if(additions.isNotEmpty()) PrivateStore.putTasks(data,existing+additions)
        return additions
    }
    fun remove(data:JSONObject,id:String) { data.optJSONObject(KEY)?.remove(id) }
}

/** Narrow, human-reviewed setup format, not a backup/restore, account or medical prescription.
 * No active schedules, permissions, phone numbers, relay settings or histories are accepted. */
object StarterProfiles {
    const val SCHEMA="eden-anchor-starter-v1"
    const val MAX_BYTES=64*1024
    private val idPattern=Regex("[a-zA-Z0-9_-]{1,48}")
    private fun keys(o:JSONObject,allowed:Set<String>) {
        require(o.keys().asSequence().all { it in allowed })
    }
    private fun str(o:JSONObject,k:String,max:Int,required:Boolean=false):String {
        if(!o.has(k)) { require(!required);return "" }
        val value=o.get(k)
        require(value is String && value.length<=max)
        val clean=value.trim()
        require(!required||clean.isNotBlank())
        return clean
    }
    private fun id(o:JSONObject)=str(o,"id",48,true).also { require(idPattern.matches(it)) }
    private fun rows(o:JSONObject,k:String,max:Int):List<JSONObject> {
        if(!o.has(k))return emptyList()
        val a=o.getJSONArray(k);require(a.length()<=max)
        return (0 until a.length()).map { a.getJSONObject(it) }
    }
    fun read(input:InputStream):StarterProfile {
        val output=ByteArrayOutputStream()
        val bytes=ByteArray(4096)
        while(true) {
            val n=input.read(bytes)
            if(n<0)break
            require(n>0 && output.size()+n<=MAX_BYTES)
            output.write(bytes,0,n)
        }
        val decoded=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(output.toByteArray())).toString()
        return parse(decoded)
    }
    fun parse(raw:String):StarterProfile {
        require(raw.toByteArray(Charsets.UTF_8).size<=MAX_BYTES)
        val tokener=JSONTokener(raw.trim())
        val root=tokener.nextValue() as? JSONObject ?: error("Invalid starter file")
        require(!tokener.more())
        keys(root,setOf("schema","name","plan","people","anchors","tasks","resources","prompts","notebooks"))
        require(root.get("schema")==SCHEMA)
        val name=str(root,"name",32);require(PreferredName.valid(name))
        val plan=linkedMapOf<SafetyField,String>()
        if(root.has("plan")) {
            val o=root.getJSONObject("plan")
            keys(o,SafetyField.entries.map { it.key }.toSet())
            SafetyField.entries.forEach { f -> str(o,f.key,SafetyPlan.MAX_LENGTH).takeIf { it.isNotBlank() }?.let { plan[f]=it } }
        }
        val people=rows(root,"people",10).map { o ->
            keys(o,setOf("id","name","relationship","situations","strengths","boundaries","availability"))
            val tags=if(o.has("situations")) o.getJSONArray("situations") else org.json.JSONArray()
            require(tags.length()<=SupportSituation.entries.size)
            val situations=(0 until tags.length()).map { SupportSituation.valueOf(tags.getString(it)) }.toSet()
            StarterPerson(id(o),str(o,"name",80,true),str(o,"relationship",80),situations,str(o,"strengths",1000),str(o,"boundaries",1000),str(o,"availability",1000))
        }
        val anchors=rows(root,"anchors",20).map { o ->
            keys(o,setOf("id","kind","title","body"))
            StarterAnchor(id(o),AnchorKind.valueOf(str(o,"kind",40,true)),str(o,"title",PersonalAnchors.MAX_TITLE,true),str(o,"body",PersonalAnchors.MAX_BODY,true))
        }
        val tasks=rows(root,"tasks",StarterDrafts.LIMIT).map { o ->
            keys(o,setOf("id","kind","title","dose","directions","hour","minute","days"))
            require(o.has("hour")==o.has("minute"))
            val hour=if(o.has("hour")) o.get("hour") as? Int ?: error("Invalid hour") else null
            val minute=if(o.has("minute")) o.get("minute") as? Int ?: error("Invalid minute") else null
            val task=StarterTask(id(o),TaskKind.valueOf(str(o,"kind",30,true)),str(o,"title",120,true),str(o,"dose",80),str(o,"directions",500),hour,minute,PrivateStore.readDays(o))
            require(hour==null || (task.kind!=TaskKind.MEDICATION && hour in 0..23 && minute!=null && minute in 0..59))
            require(!o.has("days") || (hour!=null && task.kind!=TaskKind.MEDICATION))
            require(task.kind==TaskKind.MEDICATION || (task.dose.isBlank()&&task.directions.isBlank()))
            task
        }
        val resources=rows(root,"resources",30).map { o ->
            keys(o,setOf("id","kind","title","url","note"))
            SavedResource("starter-"+id(o),ResourceKind.valueOf(str(o,"kind",30,true)),str(o,"title",ResourceShelf.MAX_TITLE,true),str(o,"url",ResourceShelf.MAX_URL),str(o,"note",ResourceShelf.MAX_NOTE)).also { require(ResourceShelf.valid(it)) }
        }
        val notebooks=rows(root,"notebooks",CustomNotebooks.LIMIT).map { o ->
            keys(o,setOf("id","name"))
            CustomNotebook("starter-"+id(o),str(o,"name",CustomNotebooks.MAX_NAME,true)).also { require(CustomNotebooks.valid(it) && NotebookKind.entries.none { k -> k.label.equals(it.name,true) }) }
        }
        require(notebooks.map { it.id }.distinct().size==notebooks.size && notebooks.map { it.name.lowercase(java.util.Locale.ROOT) }.distinct().size==notebooks.size)
        val prompts=rows(root,"prompts",StarterPrompts.LIMIT).map { o ->
            keys(o,setOf("id","kind","title","prompt","notebookId","reference"))
            val notebookId=str(o,"notebookId",48).takeIf { it.isNotBlank() }?.let { "starter-"+it }.orEmpty()
            val kind=NotebookKind.valueOf(str(o,"kind",30,true))
            require(notebookId.isBlank() || (kind==NotebookKind.OTHER && notebooks.any { it.id==notebookId }))
            val reference=if(o.has("reference"))o.get("reference") as? Boolean ?: error("Invalid reference flag") else false
            StarterPrompt(id(o),kind,str(o,"title",JournalEntries.MAX_TITLE,true),str(o,"prompt",2000,true),notebookId,reference)
        }
        require(resources.map { it.id }.distinct().size==resources.size && prompts.map { it.id }.distinct().size==prompts.size)
        require(people.map { it.id }.toSet().size==people.size && anchors.map { it.id }.toSet().size==anchors.size && tasks.map { it.id }.toSet().size==tasks.size)
        require(name.isNotBlank()||plan.isNotEmpty()||people.isNotEmpty()||anchors.isNotEmpty()||tasks.isNotEmpty()||resources.isNotEmpty()||prompts.isNotEmpty()||notebooks.isNotEmpty())
        return StarterProfile(name,plan,people,anchors,tasks,resources,prompts,notebooks)
    }
    /** Modify caller-owned copy only; persistent store transaction is performed by Activity after review. */
    fun apply(data:JSONObject,p:StarterProfile,selected:Set<StarterSection>) {
        if(StarterSection.NAME in selected && p.name.isNotBlank() && !data.has("preferredName")) PreferredName.write(data,p.name)
        if(StarterSection.PLAN in selected) p.plan.forEach { (field,value) ->
            if(SafetyPlan.read(data,field).isBlank())SafetyPlan.write(data,field,value)
        }
        if(StarterSection.PEOPLE in selected) p.people.forEach { person ->
            val all=SupportPeople.read(data)
            val id="starter-"+person.id
            if(all.size<100 && all.none { it.id==id || it.name.equals(person.name,true) })
                SupportPeople.write(data,SupportPerson(id,person.name,person.relationship,situations=person.situations,strengths=person.strengths,boundaries=person.boundaries,availability=person.availability))
        }
        if(StarterSection.ANCHORS in selected) p.anchors.forEach { item ->
            val all=PersonalAnchors.read(data)
            val id="starter-"+item.id
            if(all.size<PersonalAnchors.MAX_ITEMS && all.none { it.id==id || it.title.equals(item.title,true) })
                PersonalAnchors.write(data,PersonalAnchor(id,item.kind,item.title,item.body))
        }
        if(StarterSection.TASKS in selected) p.tasks.forEach { StarterDrafts.add(data,it) }
        if(StarterSection.RESOURCES in selected) p.resources.forEach { item ->
            val all=ResourceShelf.read(data)
            if(all.size<ResourceShelf.MAX_ITEMS && all.none { it.id==item.id || it.title.equals(item.title,true) }) ResourceShelf.write(data,item)
        }
        if(StarterSection.JOURNAL in selected) {
            val notebookIds=mutableMapOf<String,String>()
            p.notebooks.forEach { n ->
                val all=CustomNotebooks.read(data)
                val existing=all.firstOrNull { it.id==n.id || it.name.equals(n.name,true) }
                if(existing!=null) notebookIds[n.id]=existing.id
                else if(all.size<CustomNotebooks.LIMIT) { CustomNotebooks.write(data,n);notebookIds[n.id]=n.id }
            }
            p.prompts.forEach { StarterPrompts.add(data,it.copy(notebookId=notebookIds[it.notebookId].orEmpty())) }
        }
    }
}
