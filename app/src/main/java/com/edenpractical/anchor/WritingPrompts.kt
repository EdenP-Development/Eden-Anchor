package com.edenpractical.anchor

/** Optional empty-field ideas. Never page contents, mood inference, or stored answers. */
object WritingPrompts {
    private val journalIdeas = mapOf(
        NotebookKind.DAILY to listOf(
            "Today started with…",
            "Something I keep thinking about is…",
            "One thing that happened today was…",
            "Right now, I could use…",
            "The part of today I want to remember is…",
            "I didn't expect…",
            "If I could tell someone one thing about today…",
            "Something that made me laugh was…",
            "A moment I want to look back on…",
            "What I haven't had time to say is…"
        ),
        NotebookKind.SELF to listOf(
            "Something I like about myself is…",
            "I handled something well when…",
            "One thing I'm proud of is…",
            "A quality I appreciate in myself is…",
            "Someone's compliment that stayed with me…",
            "A little thing I did that mattered…",
            "I feel like myself when…",
            "Something I care about is…",
            "A skill I've been building is…",
            "Something I would tell a friend about myself…"
        ),
        NotebookKind.GOOD to listOf(
            "A little bit of good from today…",
            "Someone made me smile when…",
            "Something I appreciate at home is…",
            "An ordinary moment that meant something…",
            "A memory that makes me smile…",
            "Something I was glad to have today…",
            "Someone I enjoyed talking to…",
            "A small kindness I noticed…",
            "One thing I don't want to take for granted…",
            "Something I'm looking forward to…"
        ),
        NotebookKind.TRIGGERS to listOf(
            "Just before I noticed a change, I was…",
            "What was happening around me was…",
            "In my body, I noticed…",
            "A thought that kept coming up was…",
            "I felt a change when…",
            "What helped, if anything, was…",
            "What I wish I had been able to say…",
            "The situation felt different because…",
            "Something I noticed afterward…",
            "What I'd like to remember next time…"
        ),
        NotebookKind.GROWTH to listOf(
            "One thing I'd like to try differently…",
            "Something that worked a little better…",
            "A habit I'm practicing is…",
            "One change I'd like to make at my own pace…",
            "A small step I can try…",
            "Something I learned about myself…",
            "An approach that hasn't worked for me…",
            "Something I want help figuring out…",
            "A moment I managed differently…",
            "What I want to practice next…"
        ),
        NotebookKind.GOALS to listOf(
            "Something I want to make time for…",
            "A small goal I could start with…",
            "I'd like to learn more about…",
            "Something I'd like to work toward…",
            "One idea I haven't explored yet…",
            "A future moment I look forward to…",
            "A goal that matters to me because…",
            "I'm not sure yet, but I might like…",
            "One thing that could help me get started…",
            "Something I can revisit later…"
        ),
        NotebookKind.THERAPY to listOf(
            "A question I want to bring up…",
            "Something I haven't found words for yet…",
            "I'd like help understanding…",
            "One thing that happened since my last visit…",
            "Something I tried and how it went…",
            "I'd like to talk about a pattern I noticed…",
            "A concern I don't want to forget…",
            "Something I've been avoiding talking about…",
            "One change I'd like to discuss…",
            "What I'd like to get out of the next visit…"
        ),
        NotebookKind.OTHER to listOf(
            "Something I want to keep here…",
            "An idea I don't want to lose…",
            "A thought worth writing down…",
            "A question for later…",
            "Something I want to remember…",
            "A note to my future self…",
            "Here's what I'm thinking about…",
            "A detail that might matter later…",
            "A few words about this…",
            "If I come back to this page, I want to remember…"
        )
    )
    private val checkInIdeas = listOf(
        "What was happening just before this?",
        "Anything on your mind right now?",
        "Something that helped or made things harder…",
        "What do you notice in this moment?",
        "Is there something you want to remember?",
        "A few words about how things are going…",
        "Something you wish you could say…",
        "What would help right now, if anything?",
        "One thing that stood out to you…",
        "Anything you want to come back to later?"
    )
    private fun choose(ideas:List<String>, day:Long):String = ideas[Math.floorMod(day,ideas.size.toLong()).toInt()]
    fun journal(kind:NotebookKind, day:Long):String = choose(journalIdeas.getValue(kind),day)
    fun checkIn(day:Long):String = choose(checkInIdeas,day)
}
