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
                "Hey, take a second for yourself.",
                "How's it going? Take a quick look at your day.",
                "You've got something on your list. Take it one step at a time.",
                "Time to check in for a second.",
                "Take a little time for yourself today.",
                "Something's due. See what's next when you can.",
                "A pause might be good right now. Check in when you're ready.",
                "Take a minute. How's your routine going?",
                "You don't need to do everything at once. Just look at what's next.",
                "Don't forget about yourself today.",
                "Whatever kind of day it's been, take a second to check in.",
                "A little check-in to see how you're doing.",
                "Time for a breather and a look at your list.",
                "Just take the next small step.",
                "If the day's been busy, check what you meant to do.",
                "Hey, how are things coming along?",
                "Give yourself a minute to get situated.",
                "Take a look at what you have planned."
            )
            Context.FOCUS -> listOf(
                "Make a little time for that thing you wanted to do.",
                "One thing at a time is enough right now.",
                "Hey, take a moment to get back to what matters to you.",
                "Ready to pick up where you left off?",
                "Start with what feels manageable.",
                "Remember that thing you wanted to get done?",
                "Take a second and look at what you planned.",
                "Give yourself a little room to finish something.",
                "You can start small; it doesn't have to be perfect.",
                "Try the next little step.",
                "It's okay to pause and see where you are.",
                "When you're ready, pick that thing back up.",
                "Put the other stuff aside for a moment if you can.",
                "Think about what you wanted to make time for.",
                "A few minutes on that task might be all you need to start.",
                "Take a moment to decide what matters right now.",
                "You can do one thing without doing everything.",
                "See how far you've gotten so far."
            )
            Context.SUPPORT -> listOf(
                "If you need someone, it's okay to reach out.",
                "You don't have to have the perfect words to ask for help.",
                "Take a look at the people you can talk to.",
                "You don't have to figure everything out by yourself.",
                "Is there someone you'd feel comfortable talking to?",
                "Sometimes a little company is all you want.",
                "There's nothing wrong with asking for a hand.",
                "Feel like talking to someone?",
                "You don't need a big reason to reach out.",
                "Your plan is there if you'd like to look it over.",
                "If you want company, you can ask for it.",
                "You can tell someone what's on your mind.",
                "A random question is enough of a reason to say hello.",
                "If someone's busy, you can try another person.",
                "Take a minute to think about who might help.",
                "You don't have to explain it all at once.",
                "Want someone to listen for a bit?",
                "It's okay to need some time or some company."
            )
        }
        ReminderTone.BALANCED -> when(context) {
            Context.ROUTINE -> listOf(
                "Hey, time to check in.",
                "Take a minute and see what's on your list.",
                "How's your routine coming along?",
                "Quick check-in, then get on with your day.",
                "What's the next thing you had planned?",
                "Make a little time for yourself too.",
                "Quick pause. How's your day going?",
                "Take a look at what you still have to do.",
                "Something's waiting on your list. Take a look.",
                "A minute to check in might help you get back on track.",
                "Hey, check your routine before getting too busy.",
                "Before the day gets away from you, take a second.",
                "You've got other things going on, but don't forget yourself.",
                "Make sure you know what's next.",
                "You can pick this back up right here.",
                "Take a minute to see what needs your attention.",
                "Check in with yourself for a bit.",
                "A little pause now might make things easier later."
            )
            Context.FOCUS -> listOf(
                "Hey, remember what you wanted to get done?",
                "Take a look at what you meant to do before moving on.",
                "One thing first. What was on your list?",
                "Give that task another look.",
                "Make time for the thing you meant to get done.",
                "Quick pause. What's next?",
                "Come back to what you were working on.",
                "You've got something waiting. Take a look.",
                "Take a second to reset and choose what's next.",
                "How's that thing you wanted to finish coming along?",
                "Give yourself a few minutes to work on it.",
                "Pick up where you left off.",
                "The other stuff can wait a little while if you let it.",
                "You set time aside for a reason. Give it a shot.",
                "Get one thing done before starting five more.",
                "If you got distracted, that's okay. Come back to it.",
                "Take a quick look at that goal.",
                "No need to rush. Just start."
            )
            Context.SUPPORT -> listOf(
                "Need a hand? Take a look at who you can reach out to.",
                "Hey, take a minute to look at your plan.",
                "If you want to talk, pick someone who feels right.",
                "Think about who would be helpful right now.",
                "You can ask someone to listen, not just give advice.",
                "Your plan is there when you need it.",
                "It's okay to ask someone to check in.",
                "Quick pause. Would some company help?",
                "If you can't explain it yet, you can still say hello.",
                "Want a familiar voice? See who's available.",
                "Take a second to decide if you'd like a hand.",
                "You don't have to be having a bad day to talk to someone.",
                "It's okay to tell someone you need a bit of time.",
                "Pick someone who knows how to help with this.",
                "If that person can't talk now, try someone else.",
                "Not sure what to say? Start with what's on your mind.",
                "Want to share something good today?",
                "You can ask for help without having a solution first."
            )
        }
        ReminderTone.DIRECT -> when(context) {
            Context.ROUTINE -> listOf(
                "Hey, check your list for a second.",
                "Time to check in. Keep it simple.",
                "Don't lose track of the day. Take a look at what's due.",
                "Look at your list and decide what's next.",
                "Your check-in is due. Take a minute.",
                "Pause and see what you still need to do.",
                "Make a little time for the things you planned.",
                "Quick check-in, then carry on.",
                "See what's due before moving on.",
                "Take a look at your routine now.",
                "Get back on track one thing at a time.",
                "Hey, take a second. What's next on your list?",
                "Something's due. Take a look before you move on.",
                "Time to look after yourself for a minute.",
                "Give the next thing your attention.",
                "Check what you've actually done, not what you meant to do.",
                "Take a moment and decide what's realistic right now.",
                "One honest check-in. That's the next thing."
            )
            Context.FOCUS -> listOf(
                "Check what you wanted to finish before moving on.",
                "Hey, pause for a second. What were you doing?",
                "Stick with one thing for a little while.",
                "Take a look at what you meant to do.",
                "One thing first. Look at your plan.",
                "Time to get back to that task.",
                "Quick reset. See what's next.",
                "You made a plan. Give it some attention.",
                "Start with the next step you can actually do.",
                "Before moving on, check what you planned.",
                "Come back to what you set out to do.",
                "Take a minute and sort out your priorities.",
                "Put your attention on one thing instead of ten.",
                "If you got sidetracked, come back to it.",
                "It's time to give that thing a fair shot.",
                "Take the next step, even if it's a small one.",
                "No need to do it perfectly. Just see where you stand.",
                "Check what you meant to make time for."
            )
            Context.SUPPORT -> listOf(
                "Take a look at your plan. Decide who might help.",
                "If you need someone, say so.",
                "Hey, take a second to see who you can talk to.",
                "Remember who you chose to reach out to.",
                "Look at your plan. Would talking help?",
                "Pick someone who can help with what's going on.",
                "Before you carry on, decide if you need a hand.",
                "It's okay to just say you need some company.",
                "Take a minute to read what you wrote in your plan.",
                "Look at your options and choose what makes sense.",
                "Reaching out is up to you.",
                "Check who might be free to talk.",
                "Tell someone what's on your mind if you want to talk.",
                "You don't need to sort it all out before asking for a hand.",
                "If someone's busy, it might be a good time to reach out to another person.",
                "Check who you can reach out to if the first person is busy.",
                "If you want to catch up, go ahead and ask.",
                "Make a choice about the support you want right now."
            )
        }
    }

    fun phrase(tone:ReminderTone,context:Context,index:Int):String {
        val pool=pool(tone,context)
        return pool[Math.floorMod(index,pool.size)]
    }
}
