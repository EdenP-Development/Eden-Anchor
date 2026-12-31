package com.edenpractical.anchor

/** User chooses a need; profiles only filter by explicitly selected situations. */
enum class ReachNeed(val label:String,val situations:Set<SupportSituation>,val phrases:List<String>) {
    CHAT("I just want to talk",emptySet(),listOf(
        "Hey! What are you up to?",
        "Got a minute to catch up?",
        "I feel like talking. Are you free?")),
    QUESTION("I have a random question",emptySet(),listOf(
        "Hey, I've got a random question for you.",
        "Can I ask you something?",
        "I've been wondering about something. Got a minute?")),
    SHARE("I saw something I want to share",emptySet(),listOf(
        "Hey, I saw something I thought you'd like!",
        "I have something I want to show you.",
        "Something reminded me of you today.")),
    GOOD("Something made me happy",emptySet(),listOf(
        "Something good happened today. Can I tell you about it?",
        "Hey, this made me smile and I wanted to share it.",
        "I've got a little bit of good news!")),
    DAY_SHARE("Tell someone about my day",emptySet(),listOf(
        "Can I tell you about something that happened today?",
        "I've got a bit of my day I'd like to share with you.",
        "There's something from today I wanted to tell you about when you have time.",
        "I thought of something I wanted to talk to you about today.",
        "Got a moment later? I'd like to tell you a little about my day.",
        "I want to share one of the little things that happened today.")),
    DAY_ASK("Ask about someone's day",emptySet(),listOf(
        "What was the best part of your day?",
        "How did today go for you? I'd like to hear a little about it.",
        "Anything funny or unexpected happen today?",
        "What was on your mind most today?",
        "Was there something you were looking forward to today? How did it go?",
        "What's one thing from your day you'd like to tell me about?")),
    DAY_BOTH("Catch up with each other",emptySet(),listOf(
        "I'd like to hear about your day, and tell you a little about mine.",
        "Let's catch up when you have a minute. How have things been going?",
        "Can we tell each other a little about what we've been up to?",
        "I'd like to share a good moment from my day. What about yours?",
        "Want to swap a little story about today?",
        "When we're both free, I'd love to hear what today was like for you.")),
    LISTEN("I just need someone to listen",setOf(SupportSituation.LISTENING),listOf(
        "Can I talk to you for a bit? I think I just need someone to listen.",
        "I've got some things on my mind. Could I tell you about them?",
        "I don't really need advice right now. Can we just talk?")),
    TALK("I need someone to talk to",setOf(SupportSituation.LISTENING,SupportSituation.COMPANY),listOf(
        "Can we talk when you have a moment?",
        "I'd like to hear a familiar voice. Are you free for a call?",
        "I'm having a hard moment. Could we talk for a little bit?")),
    ALONE("I'm feeling alone",setOf(SupportSituation.COMPANY,SupportSituation.LISTENING),listOf(
        "I'm feeling a little alone right now. Could we catch up?",
        "I could use some company. Are you free to talk?",
        "I don't really want to sit with this by myself. Are you around?")),
    SORT("I need help figuring things out",setOf(SupportSituation.LISTENING,SupportSituation.PRACTICAL,SupportSituation.CALM),listOf(
        "I've got a lot on my mind. Could you help me sort it out?",
        "I could use a hand figuring out what to do next.",
        "I'm not sure what makes sense right now. Can we talk it through?")),
    PRACTICAL("I need help with something",setOf(SupportSituation.PRACTICAL,SupportSituation.ROUTINE),listOf(
        "Could you give me a hand with something when you have a chance?",
        "I've got something I need help with. Can we talk about it?",
        "I'm having a hard time getting started. Could you help me figure out a next step?")),
    CARE("I want help contacting my care team",setOf(SupportSituation.CARE),listOf(
        "Could you help me get in touch with my care team?",
        "I'd like some help reaching out to my care team.",
        "Can we talk about how to contact my care team?")),
    UNSURE("Honestly, I don't know what I need",emptySet(),listOf(
        "I'm having a hard moment. I don't know how to explain it yet. Can we talk?",
        "I don't quite know what I need, but I'd like someone to talk to.",
        "Something's on my mind and I can't find the words yet. Could you check in with me?"));

    fun writingIdea():String? = when(this) {
        DAY_SHARE -> "Think of one moment, even an ordinary one. What happened, and what would you like them to know?"
        DAY_ASK -> "Ask about something they did, noticed or enjoyed. Give them room to answer when they can."
        DAY_BOTH -> "Share one thing about your day, then make room for theirs. It doesn't have to be a big story."
        else -> null
    }

    fun matches(people:List<SupportPerson>):List<SupportPerson> =
        if(situations.isEmpty()) people else people.filter { person -> person.situations.any { it in situations } }
}
