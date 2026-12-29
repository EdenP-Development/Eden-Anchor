package com.edenpractical.anchor

import org.json.JSONArray
import org.json.JSONObject

enum class SupportSituation(val label:String) {
    LISTENING("Someone to listen"),
    CALM("Grounding or calming down"),
    ROUTINE("Routine accountability"),
    PRACTICAL("Practical help"),
    CARE("Help contacting my care team"),
    COMPANY("Company or distraction")
}

data class SupportPerson(
    val id:String, val name:String, val relationship:String="",
    val phone:String="", val situations:Set<SupportSituation> = emptySet(),
    val strengths:String="", val boundaries:String="", val availability:String=""
)

object SupportPeople {
    fun read(data:JSONObject):List<SupportPerson> {
        val array=data.optJSONObject("plan")?.optJSONArray("people") ?: return emptyList()
        return (0 until array.length()).map { i ->
            val o=array.getJSONObject(i)
            val tags=o.optJSONArray("situations") ?: JSONArray()
            val names=(0 until tags.length()).map { tags.optString(it) }.toSet()
            SupportPerson(o.getString("id"),o.getString("name"),o.optString("relationship"),o.optString("phone"),
                SupportSituation.entries.filter { it.name in names }.toSet(),o.optString("strengths"),
                o.optString("boundaries"),o.optString("availability"))
        }
    }
    fun validPhone(phone:String):Boolean = phone.isBlank() ||
        (phone.matches(Regex("[+0-9 ()-]{3,32}")) && phone.count { it.isDigit() }>=3)
    fun write(data:JSONObject, person:SupportPerson) {
        require(person.id.isNotBlank() && person.name.isNotBlank() && validPhone(person.phone))
        val plan=data.optJSONObject("plan") ?: JSONObject().also { data.put("plan",it) }
        val array=plan.optJSONArray("people") ?: JSONArray().also { plan.put("people",it) }
        val o=JSONObject().put("id",person.id).put("name",person.name.trim())
            .put("relationship",person.relationship.trim()).put("phone",person.phone.trim())
            .put("situations",JSONArray(person.situations.map { it.name }))
            .put("strengths",person.strengths.trim()).put("boundaries",person.boundaries.trim())
            .put("availability",person.availability.trim())
        for(i in 0 until array.length()) {
            if(array.getJSONObject(i).optString("id")==person.id) { array.put(i,o);return }
        }
        array.put(o)
    }
    fun remove(data:JSONObject,id:String) {
        val array=data.optJSONObject("plan")?.optJSONArray("people") ?: return
        for(i in array.length()-1 downTo 0) if(array.getJSONObject(i).optString("id")==id) array.remove(i)
    }
    fun matching(people:List<SupportPerson>, situation:SupportSituation?):List<SupportPerson> =
        if(situation==null) people else people.filter { situation in it.situations }
}
