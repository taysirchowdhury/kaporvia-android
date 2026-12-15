package com.kaporvia.android

import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*
import java.util.UUID

class PlannerRulesTest {
    private val owner=UUID.randomUUID().toString()
    private val outfit=OutfitEntity(owner,UUID.randomUUID().toString(),"Look")
    private val date=LocalDate.of(2030,2,3)
    private val now=Instant.parse("2030-02-01T00:00:00Z")
    private val at=now.plusSeconds(3600)
    private val zone=ZoneId.of("UTC")
    private val plan=CalendarPlanEntity(owner,UUID.randomUUID().toString(),outfit.id,date.toString(),reminderEnabled=true,reminderAt=at.toString())
    private fun reject(block:()->Unit) { try { block(); fail("Invalid input accepted") } catch(_:WardrobeFailure) {} }
    @Test fun calendarHandlesLeapYearsAndSundayOffset() {
        val feb=PlannerRules.monthDays(YearMonth.of(2024,2))
        assertEquals(4,feb.takeWhile { it==null }.size); assertEquals(29,feb.filterNotNull().size)
        assertEquals(LocalDate.of(2024,2,29),feb.last()); assertEquals(28,PlannerRules.monthDays(YearMonth.of(2025,2)).filterNotNull().size)
        assertEquals(LocalDate.of(2026,2,1),PlannerRules.monthDays(YearMonth.of(2026,2)).first())
    }
    @Test fun validatesFutureReminderAndOptionalNote() {
        val clean=PlannerRules.normalize(PlanDraft(outfit.id,date,"  University  ",at),now,zone)
        assertEquals("University",clean.note); assertEquals(at,clean.reminder)
        assertNull(PlannerRules.normalize(PlanDraft(outfit.id,date," "),now,zone).note)
        reject { PlannerRules.normalize(PlanDraft(outfit.id,date,reminder=now),now,zone) }
        reject { PlannerRules.normalize(PlanDraft(outfit.id,date,reminder=Instant.parse("2030-02-04T00:00:00Z")),now,zone) }
        reject { PlannerRules.normalize(PlanDraft(outfit.id,date,"x".repeat(1001)),now,zone) }
        reject { PlannerRules.normalize(PlanDraft("invalid",date),now,zone) }
    }
    @Test fun unchangedPastReminderCanBeEditedButNotRecreated() {
        assertEquals(at,PlannerRules.normalize(PlanDraft(outfit.id,date,"Updated",at),at.plusSeconds(1),zone,plan).reminder)
        reject { PlannerRules.normalize(PlanDraft(outfit.id,date,reminder=at),at.plusSeconds(1),zone) }
        reject { PlannerRules.normalize(PlanDraft(outfit.id,date,reminder=at.minusSeconds(1)),at.plusSeconds(1),zone,plan) }
    }
    @Test fun deliveryRejectsEarlyStaleArchivedForeignAndTooLate() {
        assertTrue(PlannerRules.eligible(plan,outfit,owner,at.toString(),at,zone))
        assertFalse(PlannerRules.eligible(plan,outfit,owner,at.toString(),now,zone))
        assertFalse(PlannerRules.eligible(plan,outfit,owner,at.toString(),at.plusSeconds(86400),zone))
        assertFalse(PlannerRules.eligible(plan,outfit,owner,now.toString(),at,zone))
        assertFalse(PlannerRules.eligible(plan.copy(reminderEnabled=false),outfit,owner,at.toString(),at,zone))
        assertFalse(PlannerRules.eligible(plan.copy(deletedAt=now.toString()),outfit,owner,at.toString(),at,zone))
        assertFalse(PlannerRules.eligible(plan,outfit.copy(deletedAt=now.toString()),owner,at.toString(),at,zone))
        assertFalse(PlannerRules.eligible(plan,outfit.copy(userId=UUID.randomUUID().toString()),owner,at.toString(),at,zone))
        assertFalse(PlannerRules.eligible(plan,null,owner,at.toString(),at,zone))
    }
    @Test fun activePlansAreScopedSortedAndAcknowledgementsNotStale() {
        val earlier=plan.copy(id=UUID.randomUUID().toString(),wearDate=date.minusDays(1).toString())
        assertEquals(listOf(earlier,plan),PlannerRules.active(owner,listOf(plan,earlier,plan.copy(userId=UUID.randomUUID().toString()),plan.copy(deletedAt=now.toString()))))
        assertTrue(PlannerRules.same(plan.copy(serverRevision=2,serverUpdatedAt=now.toString()),plan))
        assertFalse(PlannerRules.same(plan.copy(note="Different"),plan))
    }
}
