package com.edenpractical.anchor

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

enum class NotebookKind(val label:String,val prompt:String) {
    DAILY("My daily journal","What's on your mind today?"),
    SELF("Things I like about myself","What's one thing you appreciate about yourself?"),
    GOOD("The good things in my life","What good thing do you want to remember?"),
    TRIGGERS("Understanding my triggers","What happened, and what did you notice?"),
    GROWTH("Things I'm working on","What's something you want to work on?"),
    GOALS("My hopes and goals","What would you like to explore or work toward?"),
    THERAPY("Things to talk about in therapy","What would you like to talk about next time?"),
    OTHER("Anything else","Write whatever you want to remember.")
}
data class JournalEntry(val id:String,val kind:NotebookKind,val title:String,val body:String,
    val created:Instant,val writeOnPaper:Boolean=false,val notebookId:String="")

data class CustomNotebook(val id:String,val name:String)
object CustomNotebooks {
    private const val KEY="customNotebooks"
    const val LIMIT=30
    const val MAX_NAME=100
    fun valid(n:CustomNotebook)=n.id.isNotBlank() && n.id.length<=80 && n.name.isNotBlank() && n.name.length<=MAX_NAME
    fun read(data:JSONObject):List<CustomNotebook> {
        val a=data.optJSONArray(KEY)?:return emptyList()
        return (0 until minOf(a.length(),LIMIT)).mapNotNull { i -> runCatching {
            val o=a.getJSONObject(i);CustomNotebook(o.getString("id"),o.getString("name")).takeIf(::valid)
        }.getOrNull() }.distinctBy { it.id }
    }
    fun write(data:JSONObject,n:CustomNotebook) {
        require(valid(n))
        val all=read(data).toMutableList()
        val i=all.indexOfFirst { it.id==n.id }
        require(all.none { it.id!=n.id && it.name.equals(n.name,true) } && NotebookKind.entries.none { it.label.equals(n.name,true) })
        if(i<0) { require(all.size<LIMIT);all.add(n) } else all[i]=n
        save(data,all)
    }
    fun remove(data:JSONObject,id:String) {
        save(data,read(data).filterNot { it.id==id })
        JournalEntries.read(data).filter { it.notebookId==id }.forEach { JournalEntries.write(data,it.copy(kind=NotebookKind.OTHER,notebookId="")) }
        StarterPrompts.read(data).filter { it.notebookId==id }.forEach { StarterPrompts.update(data,it.copy(notebookId="")) }
    }
    private fun save(data:JSONObject,all:List<CustomNotebook>) {
        data.put(KEY,JSONArray().apply { all.forEach { n -> put(JSONObject().put("id",n.id).put("name",n.name)) } })
    }
}
object JournalEntries {
    private const val KEY="journalEntries"
    const val MAX_ENTRIES=500
    const val MAX_BODY=6000
    const val MAX_TITLE=100
    fun valid(entry:JournalEntry)=entry.id.isNotBlank() && entry.id.length<=80 &&
        entry.notebookId.length<=80 && (entry.notebookId.isBlank()||entry.kind==NotebookKind.OTHER) && entry.title.length<=MAX_TITLE && entry.body.isNotBlank() && entry.body.length<=MAX_BODY
    fun read(data:JSONObject):List<JournalEntry> {
        val array=data.optJSONArray(KEY)?:return emptyList()
        return (0 until minOf(array.length(),MAX_ENTRIES)).mapNotNull { index ->
            runCatching {
                val item=array.getJSONObject(index)
                JournalEntry(item.getString("id"),NotebookKind.valueOf(item.getString("kind")),
                    item.optString("title"),item.getString("body"),Instant.parse(item.getString("created")),
                    item.optBoolean("writeOnPaper"),item.optString("notebookId")).takeIf(::valid)
            }.getOrNull()
        }.distinctBy { it.id }
    }
    /** Search only the supplied local pages; never save the query or change records. */
    fun search(entries:List<JournalEntry>,custom:List<CustomNotebook>,query:String):List<JournalEntry> {
        val words=query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if(words.isEmpty())return entries
        val names=custom.associate { it.id to it.name }
        return entries.filter { entry ->
            val fields=listOf(entry.title,entry.body,names[entry.notebookId]?:entry.kind.label)
            words.all { word -> fields.any { field -> field.contains(word,ignoreCase=true) } }
        }
    }
    fun write(data:JSONObject,entry:JournalEntry) {
        require(valid(entry))
        val old=read(data).toMutableList()
        val index=old.indexOfFirst { it.id==entry.id }
        if(index<0) { require(old.size<MAX_ENTRIES);old.add(entry) } else old[index]=entry
        save(data,old)
    }
    fun remove(data:JSONObject,id:String)=save(data,read(data).filterNot { it.id==id })
    fun paper(data:JSONObject,id:String,value:Boolean) {
        val entry=read(data).firstOrNull { it.id==id }?:return
        write(data,entry.copy(writeOnPaper=value))
    }
    private fun save(data:JSONObject,entries:List<JournalEntry>) {
        data.put(KEY,JSONArray().apply {
            entries.forEach { e -> put(JSONObject().put("id",e.id).put("kind",e.kind.name)
                .put("title",e.title).put("body",e.body).put("created",e.created.toString())
                .put("writeOnPaper",e.writeOnPaper).put("notebookId",e.notebookId)) }
        })
    }
}
