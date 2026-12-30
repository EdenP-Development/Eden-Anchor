package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MedicationDetailsTest {
    @Test fun detailsAreOptionalAndPreserveTaskAndHistory() {
        val data=JSONObject().put("responses",JSONObject().put("synthetic","unchanged"))
        val task=DailyTask("test-med","Synthetic reminder",9,0,TaskKind.MEDICATION,false)
        val routine=DailyTask("test-other","Synthetic routine",8,0,TaskKind.ROUTINE,false)
        PrivateStore.putTasks(data,listOf(task,routine))
        assertEquals(MedicationInformation(),MedicationDetails.read(data,task.id))
        val info=MedicationInformation("Example label","Example instructions")
        MedicationDetails.write(data,task.id,info)
        assertEquals(info,MedicationDetails.read(data,task.id))
        assertEquals(task,PrivateStore.tasks(data).first())
        assertEquals("unchanged",data.getJSONObject("responses").getString("synthetic"))
        assertThrows(IllegalArgumentException::class.java) { MedicationDetails.write(data,routine.id,info) }
        assertThrows(IllegalArgumentException::class.java) { MedicationDetails.write(data,task.id,MedicationInformation("x".repeat(81))) }
        assertEquals(info,MedicationDetails.read(data,task.id))
        MedicationDetails.remove(data,task.id)
        assertEquals(MedicationInformation(),MedicationDetails.read(data,task.id))
        assertEquals("unchanged",data.getJSONObject("responses").getString("synthetic"))
    }
}
