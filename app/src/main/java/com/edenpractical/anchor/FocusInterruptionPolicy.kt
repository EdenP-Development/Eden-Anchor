package com.edenpractical.anchor

/**
 * Pure decision rules for a future, explicitly started on-device focus session.
 * No Android APIs, package identifiers, persistence, or side effects.
 * Caller must independently verify eligibility and authorizations at display time.
 */
internal object FocusInterruptionPolicy {
    enum class Entry { SELECTED_NONESSENTIAL, ESSENTIAL, UNSELECTED, UNKNOWN, NO_TRANSITION }
    data class Session(
        val startedAtMs: Long,
        val durationMs: Long,
        val promptCount: Int = 0,
        val lastPromptAtMs: Long? = null
    )
    data class Inputs(
        val nowMs: Long,
        val focusEnabled: Boolean,
        val session: Session?,
        val paused: Boolean,
        val usageAuthorized: Boolean,
        val overlayAuthorized: Boolean,
        val screenUnlocked: Boolean,
        val hasUnconfirmedSelectedRoutine: Boolean,
        val entry: Entry
    )
    const val COOLDOWN_MS = 10 * 60 * 1000L
    const val MAX_DURATION_MS = 60 * 60 * 1000L
    const val MAX_PROMPTS = 3

    /** Null means no interruption. A non-null result reserves one prompt in volatile session state. */
    fun reserve(input: Inputs): Session? {
        val session = input.session ?: return null
        val now = input.nowMs
        if (!input.focusEnabled || input.paused || !input.usageAuthorized ||
            !input.overlayAuthorized || !input.screenUnlocked ||
            !input.hasUnconfirmedSelectedRoutine || input.entry != Entry.SELECTED_NONESSENTIAL) return null
        if (session.startedAtMs < 0L || now < session.startedAtMs ||
            session.durationMs !in 1L..MAX_DURATION_MS ||
            now - session.startedAtMs >= session.durationMs ||
            session.promptCount !in 0 until MAX_PROMPTS) return null
        val last = session.lastPromptAtMs
        if (session.promptCount == 0 && last != null ||
            session.promptCount > 0 && last == null) return null
        if (last != null && (last < session.startedAtMs || last > now ||
                now - last < COOLDOWN_MS)) return null
        return session.copy(promptCount = session.promptCount + 1, lastPromptAtMs = now)
    }
}
