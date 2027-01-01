package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class ConnectionReminderStoreTest {
    private val first=ConnectionReminder("first","person-one",ReachNeed.DAY_SHARE,LocalTime.of(18,0),
        setOf(DayOfWeek.MONDAY,DayOfWeek.FRIDAY))
    private val second=first.copy(id="second",personId="person-two",prompt=ReachNeed.DAY_ASK,enabled=false)
    private fun fixture()=JSONObject().also {
        SupportPeople.write(it,SupportPerson("person-one","Synthetic one"))
        SupportPeople.write(it,SupportPerson("person-two","Synthetic two"))
    }
    @Test fun roundTripAndRemovalAreIndependentOfTaskProgress() {
        val local=fixture()
        ConnectionReminderStore.write(local,first)
        ConnectionReminderStore.write(local,second)
        val reopened=JSONObject(local.toString())
        assertEquals(setOf(first,second),ConnectionReminderStore.read(reopened).toSet())
        assertTrue(PrivateStore.tasks(reopened).isEmpty())
        assertFalse(reopened.has("responseLog"))
        assertFalse(reopened.has("accountability"))
        assertEquals(listOf("first"),ConnectionReminderStore.removeForPerson(reopened,"person-one"))
        assertEquals(listOf(second),ConnectionReminderStore.read(reopened))
        ConnectionReminderStore.remove(reopened,"second")
        assertFalse(reopened.has(ConnectionReminderStore.KEY))
    }
    @Test fun deviceSpecificReminderSettingsExcludedFromSnapshotAndProtectReset() {
        val local=fixture()
        assertTrue(StarterReset.canReset(local))
        ConnectionReminderStore.write(local,first)
        assertFalse(StarterReset.canReset(local))
        val inventory=PortableRecordInventory.inspect(local)
        assertTrue(ConnectionReminderStore.KEY in inventory.setupKeys)
        val restored=PortableSnapshot.decode(PortableSnapshot.encode(local))
        assertFalse(restored.has(ConnectionReminderStore.KEY))
        assertEquals(2,SupportPeople.read(restored).size)
        assertTrue(ConnectionReminderStore.read(restored).isEmpty())
        ConnectionReminderStore.remove(local,first.id)
        assertTrue(StarterReset.canReset(local))
    }
    @Test fun stalePersonAndMalformedSettingsRefuseMutation() {
        val local=fixture()
        val original=local.toString()
        assertTrue(runCatching { ConnectionReminderStore.write(local,first.copy(personId="missing")) }.isFailure)
        assertEquals(original,local.toString())
        local.put(ConnectionReminderStore.KEY,JSONObject().put("bad",JSONObject()))
        val corrupted=local.toString()
        assertTrue(runCatching { ConnectionReminderStore.read(local) }.isFailure)
        assertTrue(runCatching { ConnectionReminderStore.write(local,first) }.isFailure)
        assertEquals(corrupted,local.toString())
    }
}
