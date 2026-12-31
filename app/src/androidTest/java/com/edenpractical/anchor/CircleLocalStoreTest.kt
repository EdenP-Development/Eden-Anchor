package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import java.io.File

@RunWith(AndroidJUnit4::class)
class CircleLocalStoreTest {
    private val now=1_800_000_000_000L
    private val day=86_400_000L
    private fun id(n:Int)=n.toString(16).padStart(64,'0')
    private fun credential(gen:Long=1,token:String=id(1))=CircleCredential(token,gen,now+90*day)
    private fun item(n:Int=5,rev:Long=2,created:Long=now)=CircleInboxItem(id(2),id(n),CircleSignal.LOVE,rev,created,created+day)
    private fun withStore(block:(CircleLocalStore)->Unit) {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val raw=PrivateStore.circleStore(ctx)
        val before=raw.read()
        try { raw.write(JSONObject());block(CircleLocalStore(ctx)) } finally {raw.write(before)}
    }
    @Test fun credentialIsSeparateFromNotebookAndEncryptedAtRest()=withStore { c->
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val main=PrivateStore(ctx)
        val before=main.read().toString()
        val token=id(1)
        assertFalse(c.install(credential(token="bad"),now))
        assertFalse(c.install(credential(2),now))
        assertTrue(c.install(credential(),now))
        assertFalse(c.install(credential(token=id(8)),now))
        assertEquals(token,CircleLocalStore(ctx).credentialForRequest(now)!!.token)
        assertFalse(c.credentialForRequest(now).toString().contains(token))
        val disk=File(ctx.noBackupFilesDir,"anchor-circle-local-v1.enc").readBytes()
        assertFalse(disk.toString(Charsets.UTF_8).contains(token))
        assertEquals(before,main.read().toString())
        assertFalse(PortableSnapshot.encode(JSONObject()).toString(Charsets.UTF_8).contains(token))
        assertNull(c.credentialForRequest(now+90*day))
    }
    @Test fun rotationIsMonotonicAndForgetDoesNotChangeNotebook()=withStore { c->
        assertTrue(c.install(credential(),now))
        assertTrue(c.applyPair(CirclePair(id(2),2,false),now))
        assertFalse(c.rotate(1,credential(3,id(9)),now))
        assertFalse(c.rotate(1,credential(2,id(1)),now))
        assertTrue(c.rotate(1,credential(2,id(9)),now))
        assertFalse(c.rotate(1,credential(2,id(7)),now))
        assertEquals(id(9),c.credentialForRequest(now)!!.token)
        assertEquals(listOf(CirclePair(id(2),2,false)),c.pairs(now))
        c.forgetLocal()
        assertNull(c.credentialForRequest(now))
        assertTrue(c.pairs(now).isEmpty())
        assertTrue(c.inbox(now).isEmpty())
    }
    @Test fun persistBeforeAckAndDeduplicateAcrossStoreReconstruction()=withStore { c->
        assertTrue(c.install(credential(),now));assertTrue(c.applyPair(CirclePair(id(2),2,false),now))
        assertEquals(CircleAccept.STORED,c.accept(item(),now))
        val reopened=CircleLocalStore(InstrumentationRegistry.getInstrumentation().targetContext)
        assertEquals(listOf(item()),reopened.inbox(now))
        assertEquals(CircleAccept.ALREADY_STORED,reopened.accept(item(),now))
        assertEquals(CircleAccept.REJECTED,reopened.accept(item().copy(kind=CircleSignal.HUG),now))
        assertTrue(CircleAccept.STORED.mayAcknowledge)
        assertTrue(CircleAccept.ALREADY_STORED.mayAcknowledge)
        assertFalse(CircleAccept.REJECTED.mayAcknowledge)
        assertFalse(CircleAccept.FULL.mayAcknowledge)
    }
    @Test fun rejectUnpairedPausedStaleAndExpiredSignals()=withStore { c->
        assertEquals(CircleAccept.REJECTED,c.accept(item(),now))
        assertTrue(c.install(credential(),now));assertTrue(c.applyPair(CirclePair(id(2),2,false),now))
        assertEquals(CircleAccept.REJECTED,c.accept(item().copy(pairId=id(9)),now))
        assertEquals(CircleAccept.REJECTED,c.accept(item(created=now+301_000),now))
        assertEquals(CircleAccept.REJECTED,c.accept(item(created=now-day),now))
        assertEquals(CircleAccept.REJECTED,c.accept(item().copy(expiresAt=now+day+1),now))
        assertTrue(c.applyPair(CirclePair(id(2),3,true),now))
        assertFalse(c.applyPair(CirclePair(id(2),2,false),now))
        assertFalse(c.applyPair(CirclePair(id(2),3,false),now))
        assertEquals(CircleAccept.REJECTED,c.accept(item(rev=3),now))
        assertTrue(c.applyPair(CirclePair(id(2),4,false),now))
        assertEquals(CircleAccept.REJECTED,c.accept(item(rev=3),now))
        assertEquals(CircleAccept.STORED,c.accept(item(rev=4),now))
        assertTrue(c.inbox(now+day).isEmpty())
        c.forgetPair(id(2))
        assertFalse(c.applyPair(CirclePair(id(2),4,false),now))
        assertTrue(c.inbox(now).isEmpty())
    }
    @Test fun fullInboxDoesNotEvictUnexpiredMessagesOrAcknowledge()=withStore { c->
        assertTrue(c.install(credential(),now));assertTrue(c.applyPair(CirclePair(id(2),2,false),now))
        for(n in 100 until 100+CircleLocalStore.INBOX_LIMIT)assertEquals(CircleAccept.STORED,c.accept(item(n),now))
        assertEquals(CircleAccept.FULL,c.accept(item(999),now))
        assertEquals(CircleLocalStore.INBOX_LIMIT,c.inbox(now).size)
        assertEquals(CircleAccept.ALREADY_STORED,c.accept(item(100),now))
        assertEquals(CircleAccept.STORED,c.accept(item(999,created=now+day),now+day))
        assertEquals(1,c.inbox(now+day).size)
    }
    @Test fun privateContactNameSurvivesRevisionAndIsRemovedOnDisconnect()=withStore { c->
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(c.install(credential(),now))
        assertFalse(c.labelPair(id(2),"Test name",now))
        assertTrue(c.applyPair(CirclePair(id(2),2,false),now))
        assertFalse(c.labelPair(id(2),"x".repeat(49),now))
        assertFalse(c.labelPair(id(2),"Test\nname",now))
        assertTrue(c.labelPair(id(2)," Test name ",now))
        assertEquals(mapOf(id(2) to "Test name"),CircleLocalStore(ctx).labels(now))
        assertTrue(c.applyPair(CirclePair(id(2),3,true),now))
        assertEquals("Test name",c.labels(now)[id(2)])
        val data=File(ctx.noBackupFilesDir,"anchor-circle-local-v1.enc").readBytes().toString(Charsets.UTF_8)
        assertFalse(data.contains("Test name"))
        assertTrue(c.labelPair(id(2),"",now))
        assertTrue(c.labels(now).isEmpty())
        assertTrue(c.labelPair(id(2),"Test name",now))
        c.forgetPair(id(2))
        assertTrue(c.labels(now).isEmpty())
    }

}
