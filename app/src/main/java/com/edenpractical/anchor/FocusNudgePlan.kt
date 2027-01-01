package com.edenpractical.anchor

/**
 * Pure gate for an optional, dismissible on-device reminder card.
 * It observes no phone data itself and has no authority to block, report or mutate a task.
 * The eventual Android adapter must independently verify user choice, app eligibility,
 * current unlocked foreground and permissions. Unknown/essential apps fail open.
 */
internal object FocusNudgePlan {
    const val MINUTE=60_000L
    const val MAX_SESSION=120*MINUTE
    const val MIN_COOLDOWN=15*MINUTE
    const val MAX_PROMPTS=4
    enum class Eligibility { VERIFIED_CHOSEN_DISCRETIONARY, OTHER_OR_UNKNOWN }

    data class Session internal constructor(
        val startedAt:Long,
        val endsAt:Long,
        val lastElapsed:Long,
        val lastEntry:Long=0,
        val lastPrompt:Long?=null,
        val prompts:Int=0,
        val stopped:Boolean=false
    )

    /** Explicit user start only. All timing uses monotonic elapsed milliseconds. */
    fun start(now:Long,duration:Long):Session {
        require(now>=0 && duration in MINUTE..MAX_SESSION && now<=Long.MAX_VALUE-duration)
        return Session(now,now+duration,now)
    }

    data class Observation(
        val now:Long,
        // Positive, monotonically increasing token for an actual new foreground entry;
        // repeated polls of the same entry use the same token. No package name retained.
        val entry:Long,
        val eligibility:Eligibility,
        val verifiedForeground:Boolean,
        val unlocked:Boolean,
        val usageAllowed:Boolean,
        val overlayAllowed:Boolean,
        val focusActive:Boolean,
        val hasOpenChosenRoutine:Boolean
    )
    data class Decision(val session:Session,val showReminder:Boolean)
    fun stop(session:Session)=session.copy(stopped=true)

    fun evaluate(session:Session,o:Observation):Decision {
        if(session.stopped)return Decision(session,false)
        // Clock discontinuity, session end, consent revocation or locked screen
        // ends this ephemeral session; restart requires fresh user action.
        if(o.now<session.lastElapsed||o.now>=session.endsAt||!o.usageAllowed||
            !o.overlayAllowed||!o.unlocked)return Decision(stop(session),false)
        val current=session.copy(lastElapsed=o.now)
        if(o.entry<=0||o.entry<=current.lastEntry)return Decision(current,false)
        // Consume each entry even if ineligible or paused. Do not re-nudge on that
        // same entry when readiness changes; wait for a fresh verified transition.
        val observed=current.copy(lastEntry=o.entry)
        if(!o.verifiedForeground||o.eligibility!=Eligibility.VERIFIED_CHOSEN_DISCRETIONARY||
            !o.focusActive||!o.hasOpenChosenRoutine||observed.prompts>=MAX_PROMPTS)
            return Decision(observed,false)
        if(observed.lastPrompt?.let { o.now-it<MIN_COOLDOWN }==true)return Decision(observed,false)
        // Reserve once even if the UI cannot render, to avoid a repeated interruption.
        return Decision(observed.copy(lastPrompt=o.now,prompts=observed.prompts+1),true)
    }
}
