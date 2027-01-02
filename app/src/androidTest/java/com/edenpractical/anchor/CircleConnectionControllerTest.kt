package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CircleConnectionControllerTest {
    private val now=1_800_000_000_000L
    private fun id(n:Int)=n.toString(16).padStart(64,'0')
    private fun credential(n:Int=1,generation:Long=1)=CircleCredential(id(n),generation,now+86_400_000)
    private fun reply(status:Int,result:String,fields:JSONObject=JSONObject())=CircleReply(status,fields.put("result",result).toString())
    private fun withStore(block:(CircleLocalStore)->Unit) {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val raw=PrivateStore.circleStore(ctx)
        val before=raw.read()
        try {raw.write(JSONObject());block(CircleLocalStore(ctx))} finally {raw.write(before)}
    }
    private fun enrollment()=reply(201,"enrolled",JSONObject().put("token",id(1)).put("generation",1).put("expiresAt",now+86_400_000))
    private fun active(status:Boolean,paused:Boolean=false,revision:Int=2)=reply(200,"active",
        JSONObject().put("pairId",id(2)).put("revision",revision).apply {if(status)put("incomingPaused",paused)})
    @Test fun enrollmentStoresCredentialOnlyAfterConsentAndNeverReturnsIt()=withStore { store->
        var calls=0
        val ctl=CircleConnectionController(store,CirclePairingClient(CirclePairTransport { route,c,body->
            calls++;assertEquals(CirclePairRoute.ENROLL,route);assertNull(c);assertTrue(body.getBoolean("consent"));enrollment()
        },{now}),{now})
        assertEquals(CirclePairOutcome.DENIED,ctl.enroll(id(3),false))
        assertEquals(0,calls)
        assertEquals(CirclePairOutcome.ENROLLED,ctl.enroll(id(3),true))
        assertEquals(id(1),store.credentialForRequest(now)!!.token)
        assertEquals(CirclePairOutcome.DENIED,ctl.enroll(id(3),true))
        assertEquals(1,calls)
    }
    @Test fun forgettingDuringEnrollmentPreventsStaleInstall()=withStore { store->
        val ctl=CircleConnectionController(store,CirclePairingClient(CirclePairTransport { _,_,_->
            store.forgetLocal();enrollment()
        },{now}),{now})
        assertEquals(CirclePairOutcome.UNCONFIRMED,ctl.enroll(id(3),true))
        assertNull(store.credentialForRequest(now))
    }
    @Test fun waitDoesNotCreatePairAndActivationRequiresAuthoritativeStatus()=withStore { store->
        assertTrue(store.install(credential(),now))
        var confirmed=0
        val ctl=CircleConnectionController(store,CirclePairingClient(CirclePairTransport { route,_,_->
            when(route){
                CirclePairRoute.CONFIRM->{confirmed++;if(confirmed==1)reply(200,"waiting") else active(false)}
                CirclePairRoute.PAIR_STATUS->{assertTrue(store.pairs(now).isEmpty());active(true)}
                else->error("Unexpected route")
            }
        },{now}),{now})
        assertEquals(CirclePairOutcome.WAITING,ctl.confirm(id(2),"0123abcd",true).outcome)
        assertTrue(store.pairs(now).isEmpty())
        assertEquals(CirclePairOutcome.ACTIVE,ctl.confirm(id(2),"0123abcd",true).outcome)
        assertEquals(listOf(CirclePair(id(2),2,false)),store.pairs(now))
    }
    @Test fun rotatedCredentialRejectsStalePairStatus()=withStore { store->
        assertTrue(store.install(credential(),now))
        val ctl=CircleConnectionController(store,CirclePairingClient(CirclePairTransport { route,_,_->
            when(route){
                CirclePairRoute.CONFIRM->active(false)
                CirclePairRoute.PAIR_STATUS->{assertTrue(store.rotate(1,credential(9,2),now));active(true)}
                else->error("Unexpected route")
            }
        },{now}),{now})
        assertEquals(CirclePairOutcome.UNCONFIRMED,ctl.confirm(id(2),"0123abcd",true).outcome)
        assertTrue(store.pairs(now).isEmpty())
    }
    @Test fun pauseRequiresStatusAndDisconnectRequiresAuthenticatedRevocation()=withStore { store->
        assertTrue(store.install(credential(),now))
        assertTrue(store.applyPair(CirclePair(id(2),2,false),now))
        var paused=false;var disconnects=0
        val ctl=CircleConnectionController(store,CirclePairingClient(CirclePairTransport { route,_,body->
            when(route){
                CirclePairRoute.PAUSE->{paused=body.getBoolean("paused");reply(200,"paused")}
                CirclePairRoute.PAIR_STATUS->active(true,paused,3)
                CirclePairRoute.DISCONNECT->{disconnects++;if(disconnects==1)throw java.io.IOException("synthetic") else reply(200,"revoked")}
                else->error("Unexpected route")
            }
        },{now}),{now})
        assertEquals(CirclePairOutcome.DENIED,ctl.pause(id(7),true).outcome)
        assertEquals(CirclePairOutcome.ACTIVE,ctl.pause(id(2),true).outcome)
        assertEquals(listOf(CirclePair(id(2),3,true)),store.pairs(now))
        assertEquals(CirclePairOutcome.UNCONFIRMED,ctl.disconnect(id(2)).outcome)
        assertEquals(1,store.pairs(now).size)
        assertEquals(CirclePairOutcome.REVOKED,ctl.disconnect(id(2)).outcome)
        assertTrue(store.pairs(now).isEmpty())
        assertFalse(store.applyPair(CirclePair(id(2),4,false),now))
    }

    @Test fun newPhoneAcceptsFriendCodeAndStoresOnlyVerifiedConnection()=withStore { store->
        var calls=0
        val code="7K3MP82VND"
        val ctl=CircleConnectionController(store,CirclePairingClient(CirclePairTransport { route,c,body->
            calls++;assertEquals(CirclePairRoute.ACCEPT_CODE_NEW,route);assertNull(c)
            assertEquals(code,body.getString("friendCode"))
            reply(201,"linked",JSONObject().put("token",id(1)).put("generation",1)
                .put("expiresAt",now+86_400_000L).put("pairId",id(2)).put("revision",2))
        },{now}),{now})
        assertEquals(CirclePairOutcome.DENIED,ctl.acceptCode(code,false).outcome)
        assertEquals(0,calls)
        val connected=ctl.acceptCode(code,true)
        assertEquals(CirclePairOutcome.ACTIVE,connected.outcome)
        assertNull(connected.credential)
        assertEquals(listOf(CirclePair(id(2),2,false)),store.pairs(now))
    }
    @Test fun existingPhoneAcceptsCodeOnlyAfterAuthoritativePairStatus()=withStore { store->
        assertTrue(store.install(credential(),now))
        val code="7K3MP82VND"
        val routes=mutableListOf<CirclePairRoute>()
        val ctl=CircleConnectionController(store,CirclePairingClient(CirclePairTransport { route,_,_->
            routes.add(route)
            when(route){
                CirclePairRoute.ACCEPT_CODE->active(false)
                CirclePairRoute.PAIR_STATUS->{assertTrue(store.pairs(now).isEmpty());active(true)}
                else->error("Unexpected route")
            }
        },{now}),{now})
        assertEquals(CirclePairOutcome.ACTIVE,ctl.acceptCode(code,true).outcome)
        assertEquals(listOf(CirclePairRoute.ACCEPT_CODE,CirclePairRoute.PAIR_STATUS),routes)
        assertEquals(listOf(CirclePair(id(2),2,false)),store.pairs(now))
    }
    @Test fun resetDuringCodeAcceptanceCannotRecreateLocalConnection()=withStore { store->
        val ctl=CircleConnectionController(store,CirclePairingClient(CirclePairTransport { _,_,_->
            store.forgetLocal()
            reply(201,"linked",JSONObject().put("token",id(1)).put("generation",1)
                .put("expiresAt",now+86_400_000L).put("pairId",id(2)).put("revision",2))
        },{now}),{now})
        assertEquals(CirclePairOutcome.UNCONFIRMED,ctl.acceptCode("7K3MP82VND",true).outcome)
        assertNull(store.credentialForRequest(now))
        assertTrue(store.pairs(now).isEmpty())
    }
}
