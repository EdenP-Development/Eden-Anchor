package com.edenpractical.anchor

import android.content.Intent
import java.net.URI

/** Link secret stays in the fragment (not a request path/query). No custom scheme
 * or arbitrary origin from imports. The final HTTPS host must be a verified App Link.
 * Opening/decoding a link is never consent or a network request.
 */
internal class CircleInviteLink(val inviteId:String,val secret:String) {
    override fun toString()="CircleInviteLink(redacted)"
}
internal class CircleSetupLink(val code:String) {
    override fun toString()="CircleSetupLink(redacted)"
}
internal class CircleInviteLinkCodec(origin:String) {
    private val base=URI(origin).also {
        require(it.scheme=="https"&&it.host!=null&&it.port==-1&&it.rawUserInfo==null&&
            it.rawQuery==null&&it.rawFragment==null&&(it.rawPath.isNullOrEmpty()||it.rawPath=="/"))
    }
    private val id=Regex("[a-f0-9]{64}")
    fun encode(invite:CircleInviteLink):String {
        require(id.matches(invite.inviteId)&&id.matches(invite.secret))
        return base.resolve("/circle/invite").toASCIIString()+"#"+invite.inviteId+"."+invite.secret
    }
    fun decode(link:String):CircleInviteLink? {
        if(link.length>512)return null
        return try {
            val uri=URI(link)
            if(uri.scheme!="https"||uri.host!=base.host||uri.port!=-1||uri.rawUserInfo!=null||
                uri.rawPath!="/circle/invite"||uri.rawQuery!=null)return null
            val parts=uri.rawFragment?.split('.')?:return null
            if(parts.size!=2||!parts.all { id.matches(it) })return null
            CircleInviteLink(parts[0],parts[1])
        } catch(_:Exception) { null }
    }
    /** Private, one-use first-device link; never put the code in the path or query. */
    fun decodeSetup(link:String):CircleSetupLink? {
        if(link.length>512)return null
        return try {
            val uri=URI(link)
            if(uri.scheme!="https"||uri.host!=base.host||uri.port!=-1||uri.rawUserInfo!=null||
                uri.rawPath!="/circle/setup"||uri.rawQuery!=null)return null
            val code=uri.rawFragment?:return null
            if(!id.matches(code))return null
            CircleSetupLink(code)
        } catch(_:Exception){null}
    }
    /** Pasted text is user-entered, not a network request. Support our exact share
     * wording and complete opaque codes; do not repair/trust arbitrary URLs. */
    private fun enteredLink(value:String):String? {
        if(value.length>512)return null
        return value.trim().removePrefix("I'd like to connect with you on Eden Anchor. ").trim()
    }
    fun decodeEnteredInvite(value:String):CircleInviteLink? {
        val entered=enteredLink(value)?:return null
        val parts=entered.split('.')
        if(parts.size==2&&parts.all { id.matches(it) })return CircleInviteLink(parts[0],parts[1])
        return decode(entered)
    }
    fun decodeEnteredSetup(value:String):CircleSetupLink? {
        val entered=enteredLink(value)?:return null
        if(id.matches(entered))return CircleSetupLink(entered)
        return decodeSetup(entered)
    }
    /** Use with an explicit user tap. Android chooser sends nothing itself. */
    fun shareIntent(invite:CircleInviteLink):Intent=Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT,"I'd like to connect with you on Eden Anchor. "+encode(invite)),
        "Invite someone")
}
