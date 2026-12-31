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
}
