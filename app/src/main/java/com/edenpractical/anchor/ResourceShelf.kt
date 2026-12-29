package com.edenpractical.anchor

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

enum class ResourceKind(val label:String) {
    ARTICLE("Article or website"), BOOK("Book"), VIDEO("Video or audio"), TOOL("Tool or worksheet"),
    CARE("Care-team resource"), OTHER("Something else")
}
data class SavedResource(val id:String,val kind:ResourceKind,val title:String,val url:String="",val note:String="",val favorite:Boolean=false)
object ResourceShelf {
    private const val KEY="resourceShelf"
    const val MAX_ITEMS=100
    const val MAX_TITLE=120
    const val MAX_URL=2048
    const val MAX_NOTE=3000
    // Only explicit HTTPS links; no embedded credentials, intent/file/javascript/scheme handlers.
    // Opening is a user action; we do not fetch, evaluate, crawl or endorse a saved link.
    fun webUri(value:String):URI? = runCatching {
        if(value.isBlank()||value.length>MAX_URL||value.any { it.isWhitespace()||it.isISOControl() }) return null
        URI(value).takeIf { it.scheme.equals("https",true)&&!it.host.isNullOrBlank()&&it.userInfo==null&&it.port in -1..65535 }
    }.getOrNull()
    fun valid(item:SavedResource):Boolean = item.id.isNotBlank()&&item.id.length<=80&&
        item.title.isNotBlank()&&item.title.length<=MAX_TITLE&&item.note.length<=MAX_NOTE&&
        (item.url.isEmpty()||webUri(item.url)!=null)
    fun read(data:JSONObject):List<SavedResource> {
        val a=data.optJSONArray(KEY)?:return emptyList()
        return (0 until minOf(a.length(),MAX_ITEMS)).mapNotNull { i ->
            runCatching {
                val x=a.getJSONObject(i)
                SavedResource(x.getString("id"),ResourceKind.valueOf(x.getString("kind")),x.getString("title"),
                    x.optString("url"),x.optString("note"),x.optBoolean("favorite")).takeIf(::valid)
            }.getOrNull()
        }.distinctBy { it.id }
    }
    fun write(data:JSONObject,item:SavedResource) {
        require(valid(item))
        val all=read(data).toMutableList()
        val index=all.indexOfFirst { it.id==item.id }
        if(index<0) { require(all.size<MAX_ITEMS);all.add(item) } else all[index]=item
        save(data,all)
    }
    fun remove(data:JSONObject,id:String)=save(data,read(data).filterNot { it.id==id })
    private fun save(data:JSONObject,items:List<SavedResource>) {
        val a=JSONArray()
        items.forEach { x -> a.put(JSONObject().put("id",x.id).put("kind",x.kind.name).put("title",x.title)
            .put("url",x.url).put("note",x.note).put("favorite",x.favorite)) }
        data.put(KEY,a)
    }
}
