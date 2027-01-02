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
internal object CircleFriendCode {
    private val canonical=Regex("[0-9A-HJKMNP-TV-Z]{10}")
    fun valid(value:String)=canonical.matches(value)
    fun parse(value:String):String? {
        val clean=value.trim().uppercase(java.util.Locale.ROOT)
        val joined=if(clean.length==11&&clean[5]=='-')clean.removeRange(5,6) else clean
        return joined.takeIf(::valid)
    }
    fun display(value:String):String {
        require(valid(value))
        return value.take(5)+"-"+value.drop(5)
    }
}
/** Distinct, readable first-owner grant; never interpreted as a friend invitation. */
internal object CircleSetupCode {
    private const val PREFIX="START-"
    fun valid(value:String)=value.startsWith(PREFIX)&&CircleFriendCode.valid(value.removePrefix(PREFIX))
    fun parse(value:String):String? {
        val clean=value.trim().uppercase(java.util.Locale.ROOT)
        if(!clean.startsWith(PREFIX))return null
        return CircleFriendCode.parse(clean.removePrefix(PREFIX))?.let { PREFIX+it }
    }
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
        val text=value.trim().removePrefix("I'd like to connect with you on Eden Anchor. ").trim()
        val parts=text.split('\n')
        return if(parts.size==2&&parts[1].startsWith("Friend code: ")&&
            CircleFriendCode.parse(parts[1].removePrefix("Friend code: "))!=null)parts[0].trim() else text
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
        CircleSetupCode.parse(entered)?.let { return CircleSetupLink(it) }
        return decodeSetup(entered)
    }
    fun decodeEnteredFriendCode(value:String):String? {
        if(value.length>512)return null
        val source=value.trim()
        val direct=CircleFriendCode.parse(source.removePrefix("Friend code: "))
        if(direct!=null)return direct
        val prefix="I'd like to connect with you on Eden Anchor. "
        if(!source.startsWith(prefix))return null
        val parts=source.removePrefix(prefix).split('\n')
        if(parts.size!=2||!parts[1].startsWith("Friend code: "))return null
        val link=parts[0].trim()
        if(decode(link)==null&&link!=base.resolve("/circle/invite").toASCIIString())return null
        return CircleFriendCode.parse(parts[1].removePrefix("Friend code: "))
    }
    /** Use with an explicit user tap. Android chooser sends nothing itself. */
    fun shareIntent(invite:CircleInviteLink,friendCode:String?=null):Intent=Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT,"I'd like to connect with you on Eden Anchor. "+encode(invite)+
                (friendCode?.let { "\nFriend code: "+CircleFriendCode.display(it) }?:"")),
        "Invite someone")
}
