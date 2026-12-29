package com.edenpractical.anchor

import android.content.Intent
import android.net.Uri

/** Explicit handoffs only; never initiate a call or send a message. */
object SupportContactActions {
    fun available(number:String)=number.isNotBlank() && SupportPeople.validPhone(number)
    fun dial(number:String):Intent? = if(available(number))
        Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",number,null)) else null
    fun message(number:String):Intent? = if(available(number))
        Intent(Intent.ACTION_SENDTO,Uri.fromParts("smsto",number,null))
            .putExtra("sms_body","Could you check in with me when you have a moment?") else null
}
