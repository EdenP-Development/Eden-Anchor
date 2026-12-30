package com.edenpractical.anchor

import android.content.Context
import org.json.JSONObject
import java.time.Instant

/** One interrupted editor, separate from saved and portable notebook records. */
internal data class JournalDraft(val page:JournalEntry,val original:JournalEntry?=null)

internal object JournalDrafts {
    private fun partialValid(page:JournalEntry)=page.id.isNotBlank() && page.id.length<=80 &&
        page.notebookId.length<=80 && (page.notebookId.isBlank()||page.kind==NotebookKind.OTHER) &&
        page.title.length<=JournalEntries.MAX_TITLE && page.body.length<=JournalEntries.MAX_BODY
    private fun encodePage(p:JournalEntry)=JSONObject().put("id",p.id).put("kind",p.kind.name)
        .put("title",p.title).put("body",p.body).put("created",p.created.toString())
        .put("writeOnPaper",p.writeOnPaper).put("notebookId",p.notebookId)
    private fun decodePage(o:JSONObject)=JournalEntry(o.getString("id"),NotebookKind.valueOf(o.getString("kind")),
        o.getString("title"),o.getString("body"),Instant.parse(o.getString("created")),
        o.getBoolean("writeOnPaper"),o.getString("notebookId"))
    fun valid(d:JournalDraft)=partialValid(d.page) && (d.original==null ||
        (JournalEntries.valid(d.original) && d.original.id==d.page.id && d.original.created==d.page.created))
    fun encode(d:JournalDraft):JSONObject {
        require(valid(d))
        return JSONObject().put("version",1).put("page",encodePage(d.page)).apply {
            d.original?.let { put("original",encodePage(it)) }
        }
    }
    fun decode(o:JSONObject):JournalDraft? {
        if(o.length()==0)return null
        require(o.getInt("version")==1)
        return JournalDraft(decodePage(o.getJSONObject("page")),if(o.has("original"))decodePage(o.getJSONObject("original"))else null)
            .also { require(valid(it)) }
    }
    /** Do not overwrite a page edited or removed after the draft started. */
    fun canCommit(data:JSONObject,d:JournalDraft):Boolean {
        if(!valid(d)||!JournalEntries.valid(d.page))return false
        if(d.page.notebookId.isNotBlank()&&CustomNotebooks.read(data).none { it.id==d.page.notebookId })return false
        val current=JournalEntries.read(data).firstOrNull { it.id==d.page.id }
        return current==d.original||current==d.page
    }
    fun commit(data:JSONObject,d:JournalDraft) {
        require(canCommit(data,d))
        JournalEntries.write(data,d.page)
    }
}

internal class JournalDraftStore(context:Context) {
    private val storage=PrivateStore.journalDraftStore(context)
    fun read()=JournalDrafts.decode(storage.read())
    fun write(d:JournalDraft)=storage.write(JournalDrafts.encode(d))
    fun clear()=storage.write(JSONObject())
}
