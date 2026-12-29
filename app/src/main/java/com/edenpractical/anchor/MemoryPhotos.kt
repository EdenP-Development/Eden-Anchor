package com.edenpractical.anchor

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

data class PhotoMemory(val id:String,val caption:String)
object MemoryPhotos {
    const val MAX_ITEMS=12
    const val MAX_CAPTION=100
    private const val KEY="memoryPhotos"
    private const val PREVIEW="memoryPhotoPreview"
    private const val ENCODED_LIMIT=((PhotoRecords.MAX_BYTES+2)/3)*4
    fun list(data:JSONObject):List<PhotoMemory> {
        val rows=data.optJSONArray(KEY)?:return emptyList()
        return (0 until minOf(rows.length(),MAX_ITEMS)).mapNotNull { i ->
            runCatching {
                val o=rows.getJSONObject(i)
                val id=o.getString("id")
                val caption=o.getString("caption")
                PhotoMemory(id,caption).takeIf { id.isNotBlank() && id.length<=80 && caption.length<=MAX_CAPTION }
            }.getOrNull()
        }.distinctBy { it.id }
    }
    fun available(data:JSONObject)=(data.optJSONArray(KEY)?.length()?:0)<MAX_ITEMS
    fun add(data:JSONObject,bytes:ByteArray,caption:String):String {
        require(available(data) && caption.length<=MAX_CAPTION && PhotoRecords.valid(bytes))
        val rows=data.optJSONArray(KEY)?:JSONArray().also { data.put(KEY,it) }
        val id=UUID.randomUUID().toString()
        rows.put(JSONObject().put("id",id).put("caption",caption)
            .put("image",Base64.encodeToString(bytes,Base64.NO_WRAP)))
        return id
    }
    fun remove(data:JSONObject,id:String) {
        val rows=data.optJSONArray(KEY)?:return
        data.put(KEY,JSONArray().apply {
            for(i in 0 until rows.length()) {
                val o=rows.optJSONObject(i)?:continue
                if(o.optString("id")!=id)put(o)
            }
        })
    }
    fun previewEnabled(data:JSONObject)=data.optBoolean(PREVIEW,false)
    fun setPreview(data:JSONObject,enabled:Boolean) { data.put(PREVIEW,enabled) }
    fun preview(data:JSONObject,date:LocalDate):PhotoMemory? {
        if(!previewEnabled(data))return null
        val items=list(data)
        if(items.isEmpty())return null
        return items[Math.floorMod(date.toEpochDay(),items.size.toLong()).toInt()]
    }
    fun read(data:JSONObject,id:String):Bitmap? {
        val rows=data.optJSONArray(KEY)?:return null
        val encoded=(0 until minOf(rows.length(),MAX_ITEMS)).mapNotNull { rows.optJSONObject(it) }
            .firstOrNull { it.optString("id")==id }?.optString("image")?:return null
        if(encoded.isEmpty() || encoded.length>ENCODED_LIMIT)return null
        return runCatching {
            val bytes=Base64.decode(encoded,Base64.NO_WRAP)
            if(!PhotoRecords.valid(bytes))null else BitmapFactory.decodeByteArray(bytes,0,bytes.size)
        }.getOrNull()
    }
    /** Read a user-picked content URI only; bound dimensions before decoding. No persistent URI grant. */
    fun preparePicked(resolver:ContentResolver,uri:Uri):ByteArray? {
        if(uri.scheme!="content")return null
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        val stream=resolver.openInputStream(uri)?:return null
        stream.use { BitmapFactory.decodeStream(it,null,bounds) }
        val w=bounds.outWidth;val h=bounds.outHeight
        if(w<1 || h<1 || w.toLong()*h>100_000_000L)return null
        var sample=1
        while(maxOf(w,h).toLong()>1280L*sample)sample*=2
        val options=BitmapFactory.Options().apply { inSampleSize=sample }
        val bitmap=resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,options) }?:return null
        try {
            if(maxOf(bitmap.width,bitmap.height)>2048)return null
            return PhotoRecords.prepare(bitmap)
        } finally { bitmap.recycle() }
    }
}