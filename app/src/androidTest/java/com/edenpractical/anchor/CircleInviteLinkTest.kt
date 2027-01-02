package com.edenpractical.anchor

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CircleInviteLinkTest {
    private val now=1_800_000_000_000L
    private fun id(n:Int)=n.toString(16).padStart(64,'0')
    private val codec=CircleInviteLinkCodec("https://example.invalid")
    private fun withStore(block:(CircleLocalStore)->Unit) {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val raw=PrivateStore.circleStore(ctx);val before=raw.read()
        try { raw.write(JSONObject());block(CircleLocalStore(ctx)) } finally {raw.write(before)}
    }
    private fun receipt()=CircleReply(201,JSONObject().put("result","linked").put("pairId",id(2))
        .put("revision",2).put("generation",1).put("token",id(1)).put("expiresAt",now+86_400_000L).toString())
    @Test fun shareLinkIsBoundToTrustedOriginAndDoesNotExposeSecretInRequestPath() {
        val link=codec.encode(CircleInviteLink(id(2),id(3)))
        assertEquals("https://example.invalid/circle/invite#"+id(2)+"."+id(3),link)
        assertEquals(id(3),codec.decode(link)!!.secret)
        assertFalse(codec.decode(link).toString().contains(id(3)))
        assertNull(codec.decode(link.replace("example.invalid","other.invalid")))
        assertNull(codec.decode(link.replace("https:","http:")))
        assertNull(codec.decode(link.replace("#","?secret=")))
        assertEquals(Intent.ACTION_CHOOSER,codec.shareIntent(CircleInviteLink(id(2),id(3))).action)
    }
    @Test fun firstPhoneSetupLinkUsesTrustedHostAndFragmentOnly() {
        val link="https://example.invalid/circle/setup#"+id(5)
        assertEquals(id(5),codec.decodeSetup(link)!!.code)
        assertFalse(codec.decodeSetup(link).toString().contains(id(5)))
        assertNull(codec.decode(link))
        assertNull(codec.decodeSetup(link.replace("example.invalid","other.invalid")))
        assertNull(codec.decodeSetup(link.replace("#","?code=")))
        assertNull(codec.decodeSetup(link.replace("/circle/setup","/circle/invite")))
        assertNull(codec.decodeSetup(link.replace("https:","http:")))
    }
    @Test fun pastedInvitationSupportsOriginalShareTextAndCompleteCode() {
        val link=codec.encode(CircleInviteLink(id(7),id(8)))
        val share="I'd like to connect with you on Eden Anchor. "+link
        assertEquals(id(7),codec.decodeEnteredInvite("  "+share+"\n")!!.inviteId)
        assertEquals(id(8),codec.decodeEnteredInvite(id(7)+"."+id(8))!!.secret)
        assertEquals(id(8),codec.decodeEnteredInvite(link)!!.secret)
        assertNull(codec.decodeEnteredSetup(link))
        assertNull(codec.decodeEnteredInvite("https://example.invalid/circle/invite"))
        assertNull(codec.decodeEnteredInvite(link.replace("example.invalid","other.invalid")))
        assertNull(codec.decodeEnteredInvite(link.replace("#","?secret=")))
        assertNull(codec.decodeEnteredInvite("123456"))
        assertNull(codec.decodeEnteredInvite(share+" trailing text"))
        assertNull(codec.decodeEnteredInvite(" ".repeat(513)+link))
    }
    @Test fun pastedFirstSetupAcceptsFullLinkOrCompleteCodeButNotForeignOrigin() {
        val link="https://example.invalid/circle/setup#"+id(9)
        assertEquals(id(9),codec.decodeEnteredSetup("\n"+link+" ")!!.code)
        assertEquals(id(9),codec.decodeEnteredSetup(id(9))!!.code)
        assertNull(codec.decodeEnteredInvite(id(9)))
        assertNull(codec.decodeEnteredSetup("https://example.invalid/circle/setup"))
        assertNull(codec.decodeEnteredSetup(link.replace("example.invalid","other.invalid")))
        assertNull(codec.decodeEnteredSetup(link.replace("#","?code=")))
        assertNull(codec.decodeEnteredSetup("123456"))
    }
    @Test fun readableSetupCodeIsDistinctFromFriendCodeAndForeignLinks() {
        val code="START-7K3MP82VND"
        assertEquals(code,codec.decodeEnteredSetup(" start-7k3mp-82vnd ")!!.code)
        assertEquals(code,codec.decodeEnteredSetup(code)!!.code)
        assertNull(codec.decodeEnteredFriendCode(code))
        assertNull(codec.decodeEnteredInvite(code))
        assertNull(codec.decodeEnteredSetup("7K3MP-82VND"))
        assertNull(codec.decodeEnteredSetup("START-7K3MI-82VND"))
        assertNull(codec.decodeEnteredSetup("https://other.invalid/circle/setup#"+code))
    }
    @Test fun newRecipientNeedsOnlyExplicitLinkAcceptance()=withStore { store->
        var calls=0
        val controller=CircleConnectionController(store,CirclePairingClient(CirclePairTransport { route,c,body->
            calls++;assertEquals(CirclePairRoute.ACCEPT_LINK_NEW,route);assertNull(c)
            assertEquals(setOf("consent","inviteId","secret"),body.keys().asSequence().toSet())
            receipt()
        },{now}),{now})
        assertEquals(CirclePairOutcome.DENIED,controller.acceptLink(id(2),id(3),false).outcome)
        assertEquals(0,calls)
        val result=controller.acceptLink(id(2),id(3),true)
        assertEquals(CirclePairOutcome.ACTIVE,result.outcome)
        assertNull(result.credential)
        assertEquals(1,calls)
        assertEquals(id(1),store.credentialForRequest(now)!!.token)
        assertEquals(listOf(CirclePair(id(2),2,false)),store.pairs(now))
    }
    @Test fun resetWhileAcceptingDoesNotRestoreCredentialOrConnection()=withStore { store->
        val ctl=CircleConnectionController(store,CirclePairingClient(CirclePairTransport { _,_,_->
            store.forgetLocal();receipt()
        },{now}),{now})
        assertEquals(CirclePairOutcome.UNCONFIRMED,ctl.acceptLink(id(2),id(3),true).outcome)
        assertNull(store.credentialForRequest(now))
        assertTrue(store.pairs(now).isEmpty())
    }
    @Test fun enrolledRecipientUsesSingleAcceptThenAuthoritativeStatus()=withStore { store->
        assertTrue(store.install(CircleCredential(id(1),1,now+86_400_000L),now))
        val routes=mutableListOf<CirclePairRoute>()
        val ctl=CircleConnectionController(store,CirclePairingClient(CirclePairTransport { route,c,_->
            assertNotNull(c);routes.add(route)
            val fields=JSONObject().put("result","active").put("pairId",id(2)).put("revision",2)
            if(route==CirclePairRoute.PAIR_STATUS)fields.put("incomingPaused",false)
            CircleReply(200,fields.toString())
        },{now}),{now})
        assertEquals(CirclePairOutcome.ACTIVE,ctl.acceptLink(id(2),id(3),true).outcome)
        assertEquals(listOf(CirclePairRoute.ACCEPT_LINK,CirclePairRoute.PAIR_STATUS),routes)
        assertEquals(1,store.pairs(now).size)
    }

    @Test fun friendCodeParsingAcceptsReadableFormatAndTrustedSharedText() {
        val code="7K3MP82VND"
        assertEquals(code,CircleFriendCode.parse("7k3mp-82vnd"))
        assertEquals("7K3MP-82VND",CircleFriendCode.display(code))
        assertNull(CircleFriendCode.parse("7K3MP 82VND"))
        assertNull(CircleFriendCode.parse("7K3MI82VND"))
        assertEquals(code,codec.decodeEnteredFriendCode("Friend code: 7K3MP-82VND"))
        val link=codec.encode(CircleInviteLink(id(7),id(8)))
        val message="I'd like to connect with you on Eden Anchor. "+link+"\nFriend code: 7K3MP-82VND"
        assertEquals(id(7),codec.decodeEnteredInvite(message)!!.inviteId)
        assertEquals(code,codec.decodeEnteredFriendCode(message))
        assertEquals(code,codec.decodeEnteredFriendCode(message.replace(link,"https://example.invalid/circle/invite")))
        assertNull(codec.decodeEnteredFriendCode(message.replace("example.invalid","other.invalid")))
        assertNull(codec.decodeEnteredFriendCode("123456"))
    }
}
