package com.edenpractical.anchor

/** Generic, caring prompts suitable for a dismissible interruption. No task or contact details. */
internal object FocusNudgeCopy {
    private val gentle=listOf(
        "Hey, before you get caught up, want to check your routine?",
        "Got a minute? See if there's something you meant to do.",
        "Take a breath. Is there something on your list you want to check?",
        "A little time for yourself first might feel good.",
        "Pause here for a moment and see what's waiting for you.",
        "Before you start scrolling, what did you want to make time for?",
        "Let's take this one thing at a time. Want to look at your routine?",
        "You can come back to this. How about a quick look at your list?",
        "No need to do everything at once. Just see what's next.",
        "Give yourself a moment to check in with your plans.",
        "There's time for a little break. There's also something you wanted to remember.",
        "Are you ready for one small step before you settle in?"
    )
    private val balanced=listOf(
        "Take a minute for what matters first. Then get back to this.",
        "You had something in mind for today. Check what's still open.",
        "Before you scroll, give your routine a quick look.",
        "Let's make room for the things you chose to do today.",
        "A quick check now can save you a reminder later.",
        "Take a moment to decide what deserves your attention first.",
        "You've got a plan. Check what needs your attention before you continue.",
        "You don't need to finish everything. Start by reviewing one thing.",
        "It's easy to lose track of time. Let's check your list first.",
        "Make the choice on purpose, not out of habit.",
        "Pause for a second. Look at what you wanted to get done.",
        "Check what's waiting, then decide how you want to spend your time."
    )
    private val direct=listOf(
        "You set this priority for yourself. Take a moment and follow through.",
        "Don't leave the important things on autopilot. Check your routine.",
        "You can do this. Look at what needs your attention first.",
        "Stop for a second. Remember what you wanted to make time for.",
        "A reminder only helps if you stop and consider it. Take a look.",
        "Do the next thing you choose, not just the easiest thing to tap.",
        "You've got something open. Decide what to do about it before getting distracted.",
        "Give your plans the same attention you'd give this app.",
        "You don't have to solve the whole day. Review the next step.",
        "You've made a decision about what matters. Come back to that for a minute.",
        "Be honest with yourself about what you've got time for. Check your list.",
        "Take a moment to act on the plan you made. You can come back here."
    )
    fun phrases(tone:ReminderTone):List<String> = when(tone) {
        ReminderTone.GENTLE -> gentle
        ReminderTone.BALANCED -> balanced
        ReminderTone.DIRECT -> direct
    }
}
