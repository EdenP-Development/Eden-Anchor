package com.edenpractical.anchor

/** Keep large-font and compact layouts readable without overriding system text scaling. */
object AnchorLayout {
    fun stack(widthDp:Int,fontScale:Float):Boolean =
        (widthDp in 1..359) || fontScale>=1.3f
    /** Preserve full accessible name; shorten visually only when the measured label would not fit. */
    fun notebookTabLabel(available:Float,fullWidth:Float):String = if(fullWidth<=available) "Notebooks" else "Journal"
    fun calendarColumns(widthDp:Int,fontScale:Float):Int = when {
        widthDp in 1..339 || fontScale>=1.7f -> 3
        stack(widthDp,fontScale) -> 4
        else -> 7
    }
    fun parent(tab:String,scheduled:Boolean=false):String? = when(tab) {
        "Settings","Reminders","Focus","Add task","My Balance" -> "Today"
        "Help","About","Personal preferences","Balance settings" -> "Settings"
        "Support people","My Anchors","My resources","My safety plan","Appointments" -> "Plan"
        "Mood history","Consistency" -> "History"
        "Check-in" -> if(scheduled) "Today" else null
        else -> null
    }
}
