package com.kaporvia.android.planner

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import androidx.work.WorkInfo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ReminderSchedulingTest {
    @Test fun scheduleReplaceAndCancelOwnerScopedWork() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val owner=UUID.randomUUID().toString(); val plan=UUID.randomUUID().toString()
        val manager=WorkManager.getInstance(context)
        val first=Instant.now().plusSeconds(3600).toString()
        val second=Instant.now().plusSeconds(7200).toString()
        val name=ReminderWork.name(owner,plan)
        try {
            ReminderWork.schedule(context,owner,plan,first).result.get(30,TimeUnit.SECONDS)
            val old=manager.getWorkInfosForUniqueWork(name).get(30,TimeUnit.SECONDS).single { !it.state.isFinished }
            assertTrue(ReminderWork.tag(owner) in old.tags); assertTrue(ReminderWork.marker(first) in old.tags)
            ReminderWork.schedule(context,owner,plan,second).result.get(30,TimeUnit.SECONDS)
            val next=manager.getWorkInfosForUniqueWork(name).get(30,TimeUnit.SECONDS).single { !it.state.isFinished }
            assertNotEquals(old.id,next.id); assertTrue(ReminderWork.marker(second) in next.tags)
            manager.cancelAllWorkByTag(ReminderWork.tag(owner)).result.get(30,TimeUnit.SECONDS)
            assertTrue(manager.getWorkInfosForUniqueWork(name).get(30,TimeUnit.SECONDS).all { it.state.isFinished })
            assertEquals(WorkInfo.State.CANCELLED,manager.getWorkInfoById(next.id).get(30,TimeUnit.SECONDS)?.state)
        } finally { manager.cancelAllWorkByTag(ReminderWork.tag(owner)).result.get(30,TimeUnit.SECONDS) }
    }
}
