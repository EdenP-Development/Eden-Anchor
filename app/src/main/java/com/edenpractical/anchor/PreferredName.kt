package com.edenpractical.anchor

import org.json.JSONObject

/** Optional in-app form of address; never used by background notification or relay code. */
object PreferredName {
    private const val KEY="preferredName"
    const val MAX_LENGTH=32
    fun valid(name:String):Boolean {
        val clean=name.trim()
        return clean.length<=MAX_LENGTH && clean.none {
            it.isISOControl() || (it.isWhitespace() && it!=' ') ||
                Character.getType(it)==Character.FORMAT.toInt()
        }
    }
    fun read(data:JSONObject):String? {
        val raw=data.opt(KEY) as? String ?: return null
        return raw.trim().takeIf { it.isNotEmpty() && valid(it) }
    }
    fun write(data:JSONObject,name:String) {
        require(valid(name))
        val clean=name.trim()
        if(clean.isEmpty())data.remove(KEY) else data.put(KEY,clean)
    }
    fun todayPrompt(data:JSONObject,due:Boolean):String?=read(data)?.let {
        if(due) "Hey $it, pause for a second. Let's check what's due."
        else "Hey $it, let's take today one step at a time."
    }
}