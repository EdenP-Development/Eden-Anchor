package com.edenpractical.anchor

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** User-authored SMS shortcuts stay encrypted on this phone; never sent to the circle relay. */
internal class QuickNotes(context:Context) {
    private val store=PrivateStore.quickNoteStore(context)
    fun read():List<String> {
        val array=store.read().optJSONArray("notes") ?: return emptyList()
        require(array.length()<=MAX_NOTES)
        return (0 until array.length()).map { index->array.getString(index).also { require(valid(it)) } }
    }
    fun save(note:String) {
        require(valid(note))
        val notes=read()
        if(note in notes)return
        require(notes.size<MAX_NOTES)
        write(notes+note)
    }
    fun remove(note:String) = write(read().filterNot { it==note })
    private fun write(notes:List<String>) = store.write(JSONObject().put("notes",JSONArray(notes)))
    companion object {
        const val MAX_NOTES=12
        const val MAX_LENGTH=160
        fun valid(note:String)=note.isNotBlank() && note.length<=MAX_LENGTH
    }
}
