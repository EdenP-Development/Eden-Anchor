package com.edenpractical.anchor

/** Fixed everyday notes shared only after the person chooses an external texting app action. */
enum class CircleSignal(val wireKind:String,val message:String) {
    THINKING("thinking_of_you","I'm thinking of you"),
    LOVE("love","I love you"),
    HUG("hug","Sending you a hug"),
    HERE("here_for_you","I'm here for you"),
    TALK("talk_when_free","Let's talk when we're free"),
    HEART("heart","❤️");

    fun draft(number:String)=SupportContactActions.message(number,message)
}
