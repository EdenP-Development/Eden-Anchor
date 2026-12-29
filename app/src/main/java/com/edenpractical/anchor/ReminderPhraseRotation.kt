package com.edenpractical.anchor

import android.content.SharedPreferences

/** Only independent cyclic counters are stored. No history, task identity or personal text. */
object ReminderPhraseRotation {
    @Synchronized fun post(
        prefs:SharedPreferences,tone:ReminderTone,kind:ReminderPhrases.Context,deliver:(String)->Boolean
    ):Boolean {
        val key=tone.name+"_"+kind.name
        val count=ReminderPhrases.pool(tone,kind).size
        val index=Math.floorMod(prefs.getInt(key,0),count)
        if(!deliver(ReminderPhrases.phrase(tone,kind,index))) return false
        prefs.edit().putInt(key,(index+1)%count).apply()
        return true
    }
}
