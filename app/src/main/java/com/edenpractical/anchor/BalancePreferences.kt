package com.edenpractical.anchor

import org.json.JSONObject

/** Only the selected package IDs and the start of each person's permission window are kept. */
object BalancePreferences {
    private const val KEY="balanceSelectedApps"
    const val MAX_APPS=20
    fun selection(data:JSONObject):Map<String,Long> {
        val value=data.optJSONObject(KEY)?:return emptyMap()
        return value.keys().asSequence().take(MAX_APPS).mapNotNull { app ->
            val start=value.optLong(app,0)
            if(app.isNotBlank() && start>0) app to start else null
        }.toMap()
    }
    fun setSelection(data:JSONObject,apps:Set<String>,now:Long) {
        require(apps.size<=MAX_APPS && now>0 && apps.all { it.isNotBlank() })
        val prior=selection(data)
        if(apps.isEmpty()) { clear(data);return }
        data.put(KEY,JSONObject().apply { apps.forEach { app -> put(app,prior[app]?:now) } })
    }
    fun clear(data:JSONObject) { data.remove(KEY) }
}
