package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CircleSignalClientTest {
    private val now=1_800_000_000_000L
    private val day=86_400_000L
    private fun id(n:Int)=n.toString(16).padStart(64,'0')
    private fun withStore(block:(CircleLocalStore)->Unit) {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val raw=PrivateStore.circleStore(context)
        val before=raw.read()
        try {
            raw.write(JSONObject())
            val store=CircleLocalStore(context)
            assertTrue(store.install(CircleCredential(id(1),1,now+day),now))
            assertTrue(store.applyPair(CirclePair(id(2),2,false),now))
            block(store)
        } finally { raw.write(before) }
    }
    private fun available(extra:Boolean=false,pair:Int=2,revision:Int=2):CircleReply {
        val s=JSONObject().put("pairId",id(pair)).put("eventId",id(5)).put("revision",revision)
            .put("kind",CircleSignal.LOVE.wireKind).put("createdAt",now).put("expiresAt",now+day)
        if(extra)s.put("freeText","synthetic")
        return CircleReply(200,JSONObject().put("result","available").put("signal",s).toString())
    }
    @Test fun sendOnlyFixedContractAndNeverClaimDelivery()=withStore { store->
        var calls=0
        val client=CircleSignalClient(store,CircleTransport { route,credential,body->
            calls++
            assertEquals(CircleRoute.SEND,route)
            assertEquals(id(1),credential.token)
            assertEquals(setOf("createdAt","eventId","kind","pairId","revision"),body.keys().asSequence().toSet())
            assertTrue(Regex("[a-f0-9]{64}").matches(body.getString("eventId")))
            assertEquals(CircleSignal.LOVE.wireKind,body.getString("kind"))
            CircleReply(202,JSONObject().put("result","queued").put("expiresAt",now+day).toString())
        },{now})
        assertEquals(CircleClientResult.REJECTED,client.send(id(9),CircleSignal.LOVE))
        assertEquals(CircleClientResult.QUEUED,client.send(id(2),CircleSignal.LOVE))
        assertEquals(1,calls)
    }
    @Test fun persistBeforeAckAndRetryOnlyOnNextExplicitPoll()=withStore { store->
        var acks=0
        val client=CircleSignalClient(store,CircleTransport { route,_,body->
            when(route) {
                CircleRoute.NEXT->{assertEquals(0,body.length());available()}
                CircleRoute.ACK->{
                    assertEquals(1,CircleLocalStore(InstrumentationRegistry.getInstrumentation().targetContext).inbox(now).size)
                    assertEquals(setOf("pairId","eventId","revision"),body.keys().asSequence().toSet())
                    acks++
                    if(acks==1)throw java.io.IOException("synthetic")
                    CircleReply(200,"{\"result\":\"removed\"}")
                }
                else->error("Unexpected route")
            }
        },{now})
        var alerts=0
        val alert:(CircleInboxItem)->Unit={ item->
            assertEquals(item,store.inbox(now).single())
            alerts++
        }
        assertEquals(CircleClientResult.STORED_ACK_PENDING,client.pollOne(alert))
        assertEquals(1,acks)
        assertEquals(CircleClientResult.RECEIVED,client.pollOne(alert))
        assertEquals(2,acks)
        assertEquals(1,alerts)
        assertEquals(1,store.inbox(now).size)
    }
    @Test fun staleCredentialCannotPersistOrAck()=withStore { store->
        var calls=0
        val client=CircleSignalClient(store,CircleTransport { route,_,_->
            calls++
            assertEquals(CircleRoute.NEXT,route)
            assertTrue(store.rotate(1,CircleCredential(id(9),2,now+day),now))
            available()
        },{now})
        assertEquals(CircleClientResult.REJECTED,client.pollOne())
        assertEquals(1,calls)
        assertTrue(store.inbox(now).isEmpty())
    }
    @Test fun verifiedPollRefreshesOnlyReturnedKnownPair()=withStore { store->
        assertTrue(store.applyPair(CirclePair(id(3),1,false),now))
        val calls=mutableListOf<String>()
        val client=CircleSignalClient(store,CircleTransport { route,_,body->
            calls.add(route.name)
            when(route){
                CircleRoute.NEXT->available(pair=3,revision=2)
                CircleRoute.ACK->{assertEquals(id(3),body.getString("pairId"));CircleReply(200,"{\"result\":\"removed\"}")}
                else->error("Unexpected route")
            }
        },{now})
        val result=client.pollOneVerified({true},{ pairId->
            calls.add("refresh")
            assertEquals(id(3),pairId)
            assertTrue(store.applyPair(CirclePair(pairId,2,false),now))
            CirclePairReply(CirclePairOutcome.ACTIVE,pairId=pairId,revision=2L,incomingPaused=false)
        }) { item->
            assertEquals(id(3),item.pairId)
            assertEquals(item,store.inbox(now).single())
            calls.add("alert")
        }
        assertEquals(CircleClientResult.RECEIVED,result)
        assertEquals(listOf("NEXT","refresh","alert","ACK"),calls)
    }
    @Test fun unknownPairNeverRefreshesStoresOrAcknowledges()=withStore { store->
        val client=CircleSignalClient(store,CircleTransport { route,_,_->
            assertEquals(CircleRoute.NEXT,route);available(pair=7)
        },{now})
        assertEquals(CircleClientResult.REJECTED,client.pollOneVerified({true},{
            error("Unknown pair must not refresh")
        }))
        assertTrue(store.inbox(now).isEmpty())
    }
    @Test fun pausedOrMismatchedPairDoesNotStore()=withStore { store->
        val client=CircleSignalClient(store,CircleTransport { route,_,_->
            assertEquals(CircleRoute.NEXT,route);available()
        },{now})
        for(result in listOf(
            CirclePairReply(CirclePairOutcome.ACTIVE,pairId=id(2),revision=2L,incomingPaused=true),
            CirclePairReply(CirclePairOutcome.ACTIVE,pairId=id(2),revision=3L,incomingPaused=false),
            CirclePairReply(CirclePairOutcome.ACTIVE,pairId=id(9),revision=2L,incomingPaused=false),
            CirclePairReply(CirclePairOutcome.CLOSED))){
            assertEquals(CircleClientResult.REJECTED,client.pollOneVerified({true},{result}))
        }
        assertTrue(store.inbox(now).isEmpty())
    }
    @Test fun stoppingDuringRefreshPreventsReceiptAndAlert()=withStore { store->
        var running=true
        var calls=0
        val client=CircleSignalClient(store,CircleTransport { route,_,_->
            assertEquals(CircleRoute.NEXT,route);calls++;available()
        },{now})
        assertEquals(CircleClientResult.REJECTED,client.pollOneVerified({running},{
            running=false
            CirclePairReply(CirclePairOutcome.ACTIVE,pairId=id(2),revision=2L,incomingPaused=false)
        }){error("Stopped work must not alert")})
        assertEquals(CircleClientResult.REJECTED,client.pollOneVerified({running},{error("Stopped")}))
        assertEquals(1,calls)
        assertTrue(store.inbox(now).isEmpty())
    }
    @Test fun invalidResponseAndOriginAreRejected()=withStore { store->
        val client=CircleSignalClient(store,CircleTransport { route,_,_->
            assertEquals(CircleRoute.NEXT,route);available(true)
        },{now})
        assertEquals(CircleClientResult.UNCONFIRMED,client.pollOne())
        assertTrue(store.inbox(now).isEmpty())
        for(origin in listOf("http://example.invalid","https://example.invalid/path","https://user@example.invalid","https://example.invalid?x=1","https://example.invalid:8443")) {
            try { CircleHttpsTransport(origin);fail("Accepted non-origin") } catch(_:IllegalArgumentException) {}
        }
        CircleHttpsTransport("https://example.invalid")
    }
}
