package com.edenpractical.anchor

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Explicit, setup-only export. Never serializes the private store or dated journal history. */
object StarterProfileExport {
    const val FILE_NAME="Eden-Anchor-Starter-Profile.json"
    private fun newId()=UUID.randomUUID().toString()
    private fun <T> rows(items:List<T>,row:(T)->JSONObject)=JSONArray().apply {
        items.forEach { put(row(it)) }
    }
    fun build(data:JSONObject,selected:Set<StarterSection>):ByteArray {
        require(selected.isNotEmpty()) { "Choose at least one part of your profile." }
        val root=JSONObject().put("schema",StarterProfiles.SCHEMA)
        if(StarterSection.NAME in selected) PreferredName.read(data)?.let { root.put("name",it) }
        if(StarterSection.PLAN in selected) root.put("plan",JSONObject().apply {
            SafetyField.entries.forEach { f -> SafetyPlan.read(data,f).takeIf { it.isNotBlank() }?.let { put(f.key,it) } }
        })
        if(StarterSection.PEOPLE in selected) root.put("people",rows(SupportPeople.read(data)) { p ->
            JSONObject().put("id",newId()).put("name",p.name).put("relationship",p.relationship)
                .put("situations",JSONArray(p.situations.map { it.name })).put("strengths",p.strengths)
                .put("boundaries",p.boundaries).put("availability",p.availability)
        })
        if(StarterSection.ANCHORS in selected) root.put("anchors",rows(PersonalAnchors.read(data)) { a ->
            JSONObject().put("id",newId()).put("kind",a.kind.name).put("title",a.title).put("body",a.body)
        })
        if(StarterSection.TASKS in selected) {
            val suggestions=StarterDrafts.read(data)+PrivateStore.tasks(data).map { t ->
                if(t.kind==TaskKind.MEDICATION) {
                    val info=MedicationDetails.read(data,t.id)
                    StarterTask(newId(),t.kind,t.title,info.dose,info.directions)
                } else StarterTask(newId(),t.kind,t.title,hour=t.hour,minute=t.minute,days=t.days)
            }
            root.put("tasks",rows(suggestions) { t ->
                JSONObject().put("id",newId()).put("kind",t.kind.name).put("title",t.title)
                    .put("dose",t.dose).put("directions",t.directions).apply {
                        if(t.kind!=TaskKind.MEDICATION && t.hour!=null && t.minute!=null) {
                            put("hour",t.hour);put("minute",t.minute)
                            if(t.days!=DailyTask.ALL_DAYS)put("days",JSONArray(t.days.sortedBy { it.value }.map { it.name }))
                        }
                    }
            })
        }
        if(StarterSection.RESOURCES in selected) root.put("resources",rows(ResourceShelf.read(data)) { r ->
            JSONObject().put("id",newId()).put("kind",r.kind.name).put("title",r.title).put("url",r.url).put("note",r.note)
        })
        if(StarterSection.JOURNAL in selected) {
            val notebooks=CustomNotebooks.read(data)
            val ids=notebooks.associate { it.id to newId() }
            root.put("notebooks",rows(notebooks) { n ->
                JSONObject().put("id",ids.getValue(n.id)).put("name",n.name)
            })
            root.put("prompts",rows(StarterPrompts.read(data)) { p ->
                JSONObject().put("id",newId()).put("kind",p.kind.name).put("title",p.title).put("prompt",p.prompt).apply {
                    if(p.notebookId.isNotBlank())put("notebookId",ids.getValue(p.notebookId))
                    if(p.reference)put("reference",true)
                }
            })
        }
        val json=root.toString(2)
        // Reuse the importer's bounds and schema; do not silently truncate a larger setup.
        val parsed=StarterProfiles.parse(json)
        val check=JSONObject()
        StarterProfiles.apply(check,parsed,StarterSection.entries.toSet())
        require(StarterDrafts.read(check).size==parsed.tasks.size &&
            SupportPeople.read(check).size==parsed.people.size &&
            PersonalAnchors.read(check).size==parsed.anchors.size &&
            ResourceShelf.read(check).size==parsed.resources.size &&
            CustomNotebooks.read(check).size==parsed.notebooks.size &&
            StarterPrompts.read(check).size==parsed.prompts.size) { "Some selected records would conflict on import." }
        return json.toByteArray(Charsets.UTF_8)
    }
}
