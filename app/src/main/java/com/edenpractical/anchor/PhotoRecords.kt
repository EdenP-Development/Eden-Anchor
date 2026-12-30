package com.edenpractical.anchor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.UUID

/** Small, bounded, metadata-free thumbnails stored in the existing encrypted record. */
object PhotoRecords {
    const val MAX_PHOTOS=60
    const val MAX_BYTES=64*1024
    private const val MAX_DIMENSION=640
    fun available(data:JSONObject):Boolean = (data.optJSONObject("photos")?.length() ?: 0)<MAX_PHOTOS
    fun canAttach(data:JSONObject,task:DailyTask,day:LocalDate,today:LocalDate):Boolean =
        day==today && task.kind!=TaskKind.CHECK_IN &&
            PrivateStore.tasks(data).any { it.id==task.id && it.kind==task.kind && it.occursOn(day) } && available(data)
    fun prepare(source:Bitmap):ByteArray? {
        if(source.width<1 || source.height<1)return null
        val longest=maxOf(source.width,source.height)
        val scaled=if(longest>MAX_DIMENSION) Bitmap.createScaledBitmap(source,
            maxOf(1,(source.width.toLong()*MAX_DIMENSION/longest).toInt()),
            maxOf(1,(source.height.toLong()*MAX_DIMENSION/longest).toInt()),true) else source
        try {
            for(quality in listOf(80,60,40,25)) {
                val output=ByteArrayOutputStream()
                if(!scaled.compress(Bitmap.CompressFormat.JPEG,quality,output))return null
                val bytes=output.toByteArray()
                if(bytes.size in 1..MAX_BYTES)return bytes
            }
            return null
        } finally { if(scaled!==source)scaled.recycle() }
    }
    internal fun valid(bytes:ByteArray):Boolean {
        if(bytes.size !in 4..MAX_BYTES || (bytes[0].toInt() and 255)!=255 || (bytes[1].toInt() and 255)!=216)return false
        val options=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
        return options.outWidth in 1..MAX_DIMENSION && options.outHeight in 1..MAX_DIMENSION && options.outMimeType=="image/jpeg"
    }
    fun add(data:JSONObject,bytes:ByteArray):String {
        require(available(data) && valid(bytes))
        val photos=data.optJSONObject("photos") ?: JSONObject().also { data.put("photos",it) }
        val id=UUID.randomUUID().toString()
        photos.put(id,Base64.encodeToString(bytes,Base64.NO_WRAP))
        return id
    }
    fun exists(data:JSONObject,id:String):Boolean=id.isNotBlank() && data.optJSONObject("photos")?.has(id)==true
    fun readBytes(data:JSONObject,id:String):ByteArray? {
        val encoded=data.optJSONObject("photos")?.optString(id)?.takeIf { it.isNotEmpty() && it.length<=((MAX_BYTES+2)/3)*4 } ?: return null
        return runCatching {
            val bytes=Base64.decode(encoded,Base64.NO_WRAP)
            if(!valid(bytes))null else bytes
        }.getOrNull()
    }
    fun read(data:JSONObject,id:String):Bitmap? = readBytes(data,id)?.let { BitmapFactory.decodeByteArray(it,0,it.size) }
    fun remove(data:JSONObject,id:String) { data.optJSONObject("photos")?.remove(id) }
}
