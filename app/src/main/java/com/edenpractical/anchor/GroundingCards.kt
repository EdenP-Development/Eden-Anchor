package com.edenpractical.anchor

data class GroundingStep(val title:String,val prompt:String)
enum class GroundingCard(val label:String,val steps:List<GroundingStep>) {
    SURROUNDINGS("Notice what's around you",listOf(
        GroundingStep("5 things to look at","Look around for up to five ordinary things: a color, a shape, or a small detail. If seeing isn't an option, use another sense."),
        GroundingStep("4 things to feel","Notice up to four comfortable textures, like your sleeve, chair, or the surface beneath your hands."),
        GroundingStep("3 things to listen for","Notice up to three sounds nearby if you can. It's fine to use another sense instead."),
        GroundingStep("2 familiar scents","Notice up to two safe, familiar smells if there are any. You can imagine one instead. No need to search for anything."),
        GroundingStep("1 familiar taste","Think of a taste you know, or notice one that's already there. Skip it if you'd rather.")
    )),
    FAMILIAR("Find something familiar",listOf(
        GroundingStep("Pick something nearby","Choose an ordinary object that feels comfortable to look at or touch."),
        GroundingStep("Notice the details","Look at its shape, color, or texture. No need to close your eyes."),
        GroundingStep("Take a look around","Notice where you are and what's nearby. If this isn't helpful, you can stop.")
    )),
    CATEGORIES("Think of a few simple things",listOf(
        GroundingStep("Pick something you like","Animals, flowers, colors, or another easy topic."),
        GroundingStep("Name a few","Think of a few examples. You don't have to count, remember them all, or type them in."),
        GroundingStep("Back to right now","Notice something ordinary nearby. Choose whatever would help you next.")
    ))
}
