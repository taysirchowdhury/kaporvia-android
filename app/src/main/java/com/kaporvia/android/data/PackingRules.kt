package com.kaporvia.android.data

import com.kaporvia.android.data.local.PackingListEntity
import com.kaporvia.android.data.local.PackingItemEntity
import java.time.LocalDate

internal data class PackingDraft(val title: String, val startDate: String? = null,
    val endDate: String? = null, val notes: String? = null)

internal object PackingRules {
    private fun date(value: String?): String? = WardrobeRules.optional(value)?.let {
        val parsed = runCatching { LocalDate.parse(it) }.getOrNull()
        if (parsed == null || parsed.year !in 1900..9999 || parsed.toString() != it)
            throw WardrobeFailure(WardrobeIssue.INVALID_TRIP_DATE)
        parsed.toString()
    }
    fun normalize(draft: PackingDraft): PackingDraft {
        val start = date(draft.startDate)
        val end = date(draft.endDate)
        if (start != null && end != null && end < start) throw WardrobeFailure(WardrobeIssue.INVALID_TRIP_DATE)
        return PackingDraft(WardrobeRules.name(draft.title, 120), start, end, WardrobeRules.optional(draft.notes, 1000))
    }
    fun same(a: PackingListEntity, b: PackingListEntity) =
        a.copy(serverRevision = b.serverRevision, serverCreatedAt = b.serverCreatedAt, serverUpdatedAt = b.serverUpdatedAt) == b
    fun same(a: PackingItemEntity, b: PackingItemEntity) =
        a.copy(serverRevision = b.serverRevision, serverCreatedAt = b.serverCreatedAt, serverUpdatedAt = b.serverUpdatedAt) == b
    fun visible(owner: String, tripId: String, entries: List<PackingItemEntity>, activeClothing: Set<String>) =
        entries.filter { it.userId == owner && it.packingListId == tripId && it.deletedAt == null && it.clothingItemId in activeClothing }
    fun progress(entries: List<PackingItemEntity>): Pair<Int, Int> {
        val active = entries.filter { it.deletedAt == null }.groupBy { it.clothingItemId }
        return active.values.count { links -> links.all { it.isPacked } } to active.size
    }
}
