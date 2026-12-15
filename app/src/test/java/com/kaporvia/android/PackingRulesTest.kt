package com.kaporvia.android

import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class PackingRulesTest {
    private fun id() = UUID.randomUUID().toString()
    private fun rejected(issue: WardrobeIssue, block: () -> Unit) {
        try { block(); fail("Expected $issue") } catch (e: WardrobeFailure) { assertEquals(issue, e.issue) }
    }
    @Test fun normalizesOptionalMetadata() {
        assertEquals(PackingDraft("Trip", "2026-12-20", null, null), PackingRules.normalize(PackingDraft(" Trip ", "2026-12-20", " ", " ")))
        assertEquals(PackingDraft("Trip"), PackingRules.normalize(PackingDraft("Trip")))
    }
    @Test fun rejectsInvalidTitleAndNotes() {
        rejected(WardrobeIssue.INVALID_NAME) { PackingRules.normalize(PackingDraft(" ")) }
        rejected(WardrobeIssue.INVALID_NAME) { PackingRules.normalize(PackingDraft("a".repeat(121))) }
        rejected(WardrobeIssue.INVALID_FIELD) { PackingRules.normalize(PackingDraft("Trip", notes="a".repeat(1001))) }
    }
    @Test fun validatesCalendarDatesAndRange() {
        rejected(WardrobeIssue.INVALID_TRIP_DATE) { PackingRules.normalize(PackingDraft("Trip", "2026-02-29")) }
        rejected(WardrobeIssue.INVALID_TRIP_DATE) { PackingRules.normalize(PackingDraft("Trip", "2026-12-24", "2026-12-20")) }
        assertEquals("2028-02-29", PackingRules.normalize(PackingDraft("Trip", endDate="2028-02-29")).endDate)
    }
    @Test fun visibilityIsOwnerTripAndGarmentScoped() {
        val owner=id(); val trip=id(); val garment=id(); val row=PackingItemEntity(owner,id(),trip,garment)
        assertEquals(listOf(row), PackingRules.visible(owner,trip,listOf(row,row.copy(userId=id()),row.copy(packingListId=id()),row.copy(deletedAt="deleted"),row.copy(clothingItemId=id())),setOf(garment)))
    }
    @Test fun progressCountsUniqueGarmentsNotTombstones() {
        val owner=id(); val trip=id(); val row=PackingItemEntity(owner,id(),trip,id(),true,"2026-12-08T00:00:00Z")
        assertEquals(0 to 0, PackingRules.progress(emptyList()))
        assertEquals(1 to 1, PackingRules.progress(listOf(row,row.copy(id=id()))))
        assertEquals(0 to 1, PackingRules.progress(listOf(row,row.copy(id=id(),isPacked=false,packedAt=null))))
        assertEquals(1 to 2, PackingRules.progress(listOf(row,row.copy(id=id(),clothingItemId=id(),isPacked=false,packedAt=null),row.copy(id=id(),clothingItemId=id(),deletedAt="deleted"))))
    }
    @Test fun serverAcknowledgementIsNotAStaleContentChange() {
        val trip=PackingListEntity(id(),id(),"Trip")
        assertTrue(PackingRules.same(trip,trip.copy(serverRevision=2,serverCreatedAt="a",serverUpdatedAt="b")))
        assertFalse(PackingRules.same(trip,trip.copy(title="Changed")))
        val row=PackingItemEntity(trip.userId,id(),trip.id,id())
        assertTrue(PackingRules.same(row,row.copy(serverRevision=2)))
        assertFalse(PackingRules.same(row,row.copy(isPacked=true,packedAt="2026-12-08T00:00:00Z")))
    }
}
