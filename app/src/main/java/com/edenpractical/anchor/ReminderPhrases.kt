package com.edenpractical.anchor

/** Curated, generic notification copy. Never add user or medication details here. */
object ReminderPhrases {
    enum class Context { ROUTINE, FOCUS, SUPPORT }

    fun context(support:Boolean,focus:Boolean) = when {
        support -> Context.SUPPORT
        focus -> Context.FOCUS
        else -> Context.ROUTINE
    }

    fun pool(tone:ReminderTone, context:Context):List<String> = when(tone) {
        ReminderTone.GENTLE -> when(context) {
            Context.ROUTINE -> listOf(
                "Take a moment for yourself when you're ready. It's time to check in.",
                "A little pause. How's your routine going?",
                "Hey, let's see what's on your list.",
                "One small thing at a time. Ready to check in?",
                "Make a little room for yourself today.",
                "Whenever you're ready, take a look at your routine.",
                "Let's slow down for a minute and check in.",
                "A quick check-in might make the rest of today easier.",
                "You don't need to do everything at once. Let's check in.",
                "Here's a little reminder to look after yourself.",
                "Let's take a moment and see what you need.",
                "It's time to check in. No rush to do it all."
            )
            Context.FOCUS -> listOf(
                "Let's make a little space for something you wanted to do.",
                "One thing at a time. Let's look at your chosen task.",
                "A small pause to come back to what matters to you.",
                "Ready to give your chosen task a little attention?",
                "Let's take it step by step.",
                "You picked something to focus on. Want to come back to it?",
                "Take a breath and check what you planned.",
                "Make a little space for that thing you chose.",
                "A quick look at your focus plan might help.",
                "Let's start with the next little step.",
                "It's okay to pause and check your plan.",
                "When you're ready, come back to your chosen task."
            )
            Context.SUPPORT -> listOf(
                "If you need someone, take a moment to reach out.",
                "You can ask for a little help if you need it.",
                "Take a moment to look at your support plan.",
                "You don't have to figure everything out by yourself.",
                "If it feels right, reach out to someone you chose.",
                "A quick look at your support circle might help.",
                "Remember, there's room to ask for help.",
                "Want to see who you can lean on today?",
                "Let's make a little space for support if you need it.",
                "Take a breath. Your support plan is there for you.",
                "If you'd like company, check who you can reach out to.",
                "You can take the next step with someone if you want."
            )
        }
        ReminderTone.BALANCED -> when(context) {
            Context.ROUTINE -> listOf(
                "Hey, time to check in. Let's see how things are going.",
                "Let's take a minute and look at your list.",
                "Hey, how's your routine coming along?",
                "Time for a quick check-in.",
                "One thing at a time. What's next on your list?",
                "Let's make some time for you, too. Check in when you can.",
                "Quick pause. How's your day going?",
                "Let's see what you've got left to do.",
                "You've got a check-in waiting. Ready?",
                "A little check-in can go a long way.",
                "Hey, let's get back to your routine for a minute.",
                "Before the day gets away from you, let's check in."
            )
            Context.FOCUS -> listOf(
                "Let's check in on what you planned before moving on.",
                "Hey, remember what you wanted to get done?",
                "One thing first. Let's check your focus plan.",
                "Ready to give that task another look?",
                "Let's make time for the thing you chose.",
                "Quick pause. What's next in your focus plan?",
                "Let's come back to what you were working toward.",
                "You've got a focus task waiting. Take a look.",
                "A little reset. Let's check your plan.",
                "Hey, let's see where you're at with your chosen task.",
                "Take a minute to review your focus task.",
                "Let's pick up where you left off."
            )
            Context.SUPPORT -> listOf(
                "You don't have to handle everything alone. Reach out if you need to.",
                "Hey, time to review your support plan.",
                "Need a hand? Take a look at the people you chose.",
                "Let's check who you can reach out to.",
                "This is a good moment to see what support you want.",
                "Your plan is there if you need it. Take a look.",
                "It's okay to ask someone to check in.",
                "Quick pause. Would a little support help?",
                "Let's see what your reach-out plan says.",
                "If you want someone beside you, check your support circle.",
                "Take a moment to decide whether to reach out.",
                "Hey, you can choose to ask for help. Check your plan."
            )
        }
        ReminderTone.DIRECT -> when(context) {
            Context.ROUTINE -> listOf(
                "It's time to check in. Open your routine and see what's next.",
                "Hey, quick pause. Check your routine.",
                "Let's not lose track of the day. Time to check in.",
                "Time to look at your list. Pick your next step.",
                "Your check-in is due. Let's take a minute.",
                "Pause for a second and see what's on your list.",
                "Let's make a little time for the routine you chose.",
                "Quick check-in. Then carry on with your day.",
                "Time to check in. Keep it simple.",
                "Take a look at your routine before moving on.",
                "Let's get back on track, one thing at a time.",
                "Hey, your routine needs a look. What's next?"
            )
            Context.FOCUS -> listOf(
                "Time to check in on your chosen task before moving on.",
                "Hey, pause. Check your focus plan.",
                "Let's stick with the thing you chose for a moment.",
                "Time to look at your focus task.",
                "One thing first. Review what you planned.",
                "Let's get back to your chosen task.",
                "Quick reset. Check your focus plan.",
                "You've set a priority. Let's give it a look.",
                "Time for the next step in your focus plan.",
                "Before moving on, check the task you picked.",
                "Let's come back to the plan you made.",
                "Focus time. Take a look at what you chose."
            )
            Context.SUPPORT -> listOf(
                "Time to review your reach-out plan. Choose the next step.",
                "Check your support plan. Decide what would help.",
                "Hey, take a minute to review your support options.",
                "Time to see who you chose to reach out to.",
                "Look at your plan. Would support help right now?",
                "Time to review the people you can contact.",
                "Check your reach-out plan before carrying on.",
                "Take a moment and decide whether to ask for a hand.",
                "Your support plan is ready to review.",
                "Open your plan and choose what makes sense now.",
                "Review your options. Reaching out is your choice.",
                "Let's check your support plan and pick a next step."
            )
        }
    }

    fun phrase(tone:ReminderTone,context:Context,index:Int):String {
        val pool=pool(tone,context)
        return pool[Math.floorMod(index,pool.size)]
    }
}
