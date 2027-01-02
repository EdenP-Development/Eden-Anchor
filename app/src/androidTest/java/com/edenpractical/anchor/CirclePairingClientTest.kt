package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CirclePairingClientTest {
    private val now=1_800_000_000_000L
    private fun id(n:Int)=n.toString(16).padStart(64,'0')
    private val credential=CircleCredential(id(1),1,now+86_400_000L)
    private fun reply(status:Int,result:String,fields:JSONObject=JSONObject())=CircleReply(status,fields.put("result",result).toString())
    @Test fun enrollmentAndInviteRequireExplicitConsent() {
        var calls=0
        val client=CirclePairingClient(CirclePairTransport { route,c,body->
            calls++
            assertEquals(CirclePairRoute.ENROLL,route)
            assertNull(c)
            assertEquals(setOf("code","consent"),body.keys().asSequence().toSet())
            assertTrue(body.getBoolean("consent"))
            reply(201,"enrolled",JSONObject().put("token",id(8)).put("generation",1).put("expiresAt",now+86_400_000L))
        },{now})
        assertEquals(CirclePairOutcome.DENIED,client.enroll(id(2),false).outcome)
        assertEquals(CirclePairOutcome.DENIED,client.create(credential,false).outcome)
        assertEquals(CirclePairOutcome.DENIED,client.join(credential,id(3),false).outcome)
        assertEquals(CirclePairOutcome.DENIED,client.confirm(credential,id(3),"0123abcd",false).outcome)
        assertEquals(0,calls)
        val enrolled=client.enroll(id(2),true)
        assertEquals(CirclePairOutcome.ENROLLED,enrolled.outcome)
        assertEquals(id(8),enrolled.credential!!.token)
        assertFalse(enrolled.toString().contains(id(8)))
        assertEquals(1,calls)
    }
    @Test fun readableSetupCodeRequiresConsentAndCanonicalWireFormat() {
        val setup="START-7K3MP82VND"
        var calls=0
        val client=CirclePairingClient(CirclePairTransport { route,c,body->
            calls++;assertEquals(CirclePairRoute.ENROLL,route);assertNull(c)
            assertEquals(setOf("code","consent"),body.keys().asSequence().toSet())
            assertEquals(setup,body.getString("code"))
            assertTrue(body.getBoolean("consent"))
            reply(201,"enrolled",JSONObject().put("token",id(8)).put("generation",1)
                .put("expiresAt",now+86_400_000L))
        },{now})
        assertEquals(CirclePairOutcome.DENIED,client.enroll(setup,false).outcome)
        assertEquals(CirclePairOutcome.DENIED,client.enroll("7K3MP82VND",true).outcome)
        assertEquals(CirclePairOutcome.DENIED,client.enroll("START-7K3MP-82VND",true).outcome)
        assertEquals(0,calls)
        assertEquals(CirclePairOutcome.ENROLLED,client.enroll(setup,true).outcome)
        assertEquals(1,calls)
    }
    @Test fun confirmationDoesNotBecomeLocalPairUntilAuthoritativeStatus() {
        var calls=0
        val client=CirclePairingClient(CirclePairTransport { route,_,body->
            calls++
            when(route){
                CirclePairRoute.CONFIRM->{
                    assertEquals("0123abcd",body.getString("comparisonCode"))
                    if(calls==1)reply(200,"waiting")
                    else reply(200,"active",JSONObject().put("pairId",id(2)).put("revision",2))
                }
                CirclePairRoute.PAIR_STATUS->reply(200,"active",JSONObject().put("pairId",id(2)).put("revision",3).put("incomingPaused",true))
                else->error("Unexpected route")
            }
        },{now})
        val waiting=client.confirm(credential,id(2),"0123abcd",true)
        assertEquals(CirclePairOutcome.WAITING,waiting.outcome);assertNull(waiting.pairState())
        val active=client.confirm(credential,id(2),"0123abcd",true)
        assertEquals(CirclePairOutcome.ACTIVE,active.outcome);assertNull(active.pairState())
        val status=client.pairStatus(credential,id(2))
        assertEquals(CirclePair(id(2),3,true),status.pairState())
    }
    @Test fun boundInviteResponsesAndRejectUnexpectedFields() {
        var calls=0
        val client=CirclePairingClient(CirclePairTransport { route,_,_->
            calls++
            assertEquals(CirclePairRoute.INVITE_STATUS,route)
            val f=JSONObject().put("inviteId",if(calls==1)id(3) else id(2)).put("expiresAt",now+60_000)
                .put("comparisonCode","0123abcd").put("confirmed",true)
            if(calls==2)f.put("secret",id(8))
            reply(200,"joined",f)
        },{now})
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.inviteStatus(credential,id(2)).outcome)
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.inviteStatus(credential,id(2)).outcome)
        val ok=client.inviteStatus(credential,id(2))
        assertEquals(CirclePairOutcome.JOINED,ok.outcome)
        assertEquals(true,ok.confirmed)
        assertFalse(ok.toString().contains("0123abcd"))
    }
    @Test fun pauseDisconnectAndAmbiguousFailureAreDistinct() {
        var calls=0
        val client=CirclePairingClient(CirclePairTransport { route,_,body->
            calls++
            when(route) {
                CirclePairRoute.PAUSE->reply(200,if(body.getBoolean("paused"))"paused" else "resumed")
                CirclePairRoute.DISCONNECT->throw java.io.IOException("synthetic")
                CirclePairRoute.PAIR_STATUS->reply(200,"closed")
                else->error("Unexpected route")
            }
        },{now})
        assertEquals(CirclePairOutcome.PAUSED,client.pause(credential,id(2),true).outcome)
        assertEquals(CirclePairOutcome.RESUMED,client.pause(credential,id(2),false).outcome)
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.disconnect(credential,id(2)).outcome)
        assertEquals(3,calls)
        assertEquals(CirclePairOutcome.CLOSED,client.pairStatus(credential,id(2)).outcome)
    }

    @Test fun friendRequestAndCodeRoutesUseExplicitConsentAndStrictResponses() {
        val friend="7K3MP82VND"
        var calls=0
        val client=CirclePairingClient(CirclePairTransport { route,c,body->
            calls++
            when(route){
                CirclePairRoute.CREATE_REQUEST->{
                    assertEquals(credential,c)
                    assertEquals(setOf("consent"),body.keys().asSequence().toSet())
                    reply(200,"open",JSONObject().put("inviteId",id(2)).put("secret",id(3))
                        .put("friendCode",friend).put("expiresAt",now+600_000))
                }
                CirclePairRoute.ACCEPT_CODE_NEW->{
                    assertNull(c)
                    assertEquals(setOf("friendCode","consent"),body.keys().asSequence().toSet())
                    assertEquals(friend,body.getString("friendCode"))
                    reply(201,"linked",JSONObject().put("token",id(6)).put("generation",1)
                        .put("expiresAt",now+86_400_000L).put("pairId",id(2)).put("revision",2))
                }
                CirclePairRoute.ACCEPT_CODE->{
                    assertEquals(credential,c)
                    reply(200,"active",JSONObject().put("pairId",id(2)).put("revision",2))
                }
                else->error("Unexpected route")
            }
        },{now})
        assertEquals(CirclePairOutcome.DENIED,client.createRequest(credential,false).outcome)
        assertEquals(CirclePairOutcome.DENIED,client.acceptCode(null,friend,false).outcome)
        assertEquals(CirclePairOutcome.DENIED,client.acceptCode(null,"123456",true).outcome)
        assertEquals(0,calls)
        val request=client.createRequest(credential,true)
        assertEquals(CirclePairOutcome.OPEN,request.outcome)
        assertEquals(friend,request.friendCode)
        assertFalse(request.toString().contains(friend))
        val linked=client.acceptCode(null,friend,true)
        assertEquals(CirclePairOutcome.LINKED,linked.outcome)
        assertEquals(CirclePair(id(2),2,false),linked.pairState())
        val active=client.acceptCode(credential,friend,true)
        assertEquals(CirclePairOutcome.ACTIVE,active.outcome)
        assertNull(active.pairState())
        assertEquals(3,calls)
    }
    @Test fun malformedFriendRequestAndUnexpectedResponseAreNotAccepted() {
        val client=CirclePairingClient(CirclePairTransport { route,_,_->
            if(route==CirclePairRoute.CREATE_REQUEST)reply(200,"open",JSONObject().put("inviteId",id(2))
                .put("secret",id(3)).put("friendCode","123456").put("expiresAt",now+600_000))
            else reply(200,"active",JSONObject().put("pairId",id(2)).put("revision",99))
        },{now})
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.createRequest(credential,true).outcome)
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.acceptCode(credential,"7K3MP82VND",true).outcome)
    }
    @Test fun profileResponsesRejectWrongRouteAndMismatchedAcceptance() {
        val client=CirclePairingClient(CirclePairTransport { route,_,_->
            when(route){
                CirclePairRoute.PROFILE_CODE->reply(200,"profile",JSONObject().put("profileCode","not-a-code"))
                CirclePairRoute.PROFILE_REQUESTS->reply(200,"requests",JSONObject().put("requests",org.json.JSONArray().put(
                    JSONObject().put("requestId",id(2)).put("profileCode","P-7K3MP82VND").put("direction","incoming")
                        .put("state","active").put("pairId",id(3)).put("revision",2))))
                CirclePairRoute.PROFILE_RESPOND->reply(200,"active",JSONObject().put("pairId",id(3)).put("revision",2))
                else->reply(200,"profile",JSONObject().put("profileCode","P-7K3MP82VND"))
            }
        },{now})
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.profile(credential).outcome)
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.profileRequests(credential).outcome)
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.respondFriend(credential,id(2),true).outcome)
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.respondFriend(credential,id(3),false).outcome)
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.requestFriend(credential,"P-7K3MP82VND",true).outcome)
    }
    @Test fun profileNamesAreOptionalAndOnlyShownForAuthorizedRequests() {
        val address="P-7K3MP82VND"
        var direction="incoming"
        var name="Example"
        var calls=0
        val client=CirclePairingClient(CirclePairTransport { route,_,body->
            calls++
            when(route){
                CirclePairRoute.PROFILE_NAME->reply(200,"profile",JSONObject().put("profileCode",address).apply {
                    if(body.getString("displayName").isNotBlank())put("displayName",name)
                })
                CirclePairRoute.PROFILE_REQUESTS->reply(200,"requests",JSONObject().put("requests",org.json.JSONArray().put(
                    JSONObject().put("requestId",id(2)).put("profileCode",address).put("direction",direction)
                        .put("state","pending").put("displayName",name))))
                else->error("Unexpected route")
            }
        },{now})
        assertEquals(CirclePairOutcome.DENIED,client.setProfileName(credential,"A\nB").outcome)
        assertEquals(0,calls)
        assertEquals("Example",client.setProfileName(credential,"Example").displayName)
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.setProfileName(credential,"Other").outcome)
        assertNull(client.setProfileName(credential,"").displayName)
        assertEquals("Example",client.profileRequests(credential).requests.single().displayName)
        direction="outgoing"
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.profileRequests(credential).outcome)
        direction="incoming";name="A\nB"
        assertEquals(CirclePairOutcome.UNCONFIRMED,client.profileRequests(credential).outcome)
    }
}
