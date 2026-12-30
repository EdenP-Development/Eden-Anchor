package com.edenpractical.anchor

import org.json.JSONObject

/** Personal notes only, not a diagnosis, automated risk score or dispatch rule.
 * Existing warning/actions fields remain shared with the original support plan. */
enum class SafetyField(val key:String,val label:String,val prompt:String) {
    WARNING("warning","My warning signs","What do I notice when I need help?"),
    TRIGGERS("triggers","What can set things off","What situations, feelings or changes are hard for me?"),
    ACTIONS("actions","What helps me","What steps and coping skills have I agreed to try?"),
    SUPPORT("supportActions","How someone can help","What can someone do, or avoid doing, when I reach out?"),
    SAFETY("safetySteps","My agreed safety steps","What have I agreed on with my care team to help keep me safe?"),
    GOALS("recoveryGoals","What I'm working toward","What matters to me, even when things feel hard?")
}
object SafetyPlan {
    const val MAX_LENGTH=3000
    fun read(data:JSONObject,field:SafetyField):String = data.optJSONObject("plan")?.optString(field.key).orEmpty()
    fun valid(value:String)=value.trim().length<=MAX_LENGTH
    fun write(data:JSONObject,field:SafetyField,value:String) {
        require(valid(value))
        val plan=data.optJSONObject("plan")?:JSONObject().also { data.put("plan",it) }
        plan.put(field.key,value.trim())
    }
}
