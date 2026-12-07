package com.kaporvia.android.data

import com.kaporvia.android.data.local.*

internal data class CollectionDraft(val title: String, val season: String?, val itemIds: Set<String>)
internal data class CollectionSnapshot(val collection: CollectionEntity, val links: List<CollectionItemEntity>)
internal data class CollectionCard(val snapshot: CollectionSnapshot, val items: List<ClothingItemEntity>)

internal object CollectionRules {
    fun normalize(draft: CollectionDraft) = draft.copy(title = WardrobeRules.name(draft.title, 100),
        season = WardrobeRules.optional(draft.season, 40), itemIds = draft.itemIds.map(WardrobeRules::id).toSet())

    // Memberships that reference archived garments are never counted or displayed.
    fun cards(owner: String, collections: List<CollectionEntity>, links: List<CollectionItemEntity>, items: List<ClothingItemEntity>): List<CollectionCard> {
        val active = items.filter { it.userId == owner && it.deletedAt == null }.associateBy { it.id }
        val byCollection = links.filter { it.userId == owner && it.deletedAt == null }.groupBy { it.collectionId }
        return collections.filter { it.userId == owner && it.deletedAt == null }.map { c ->
            val members = byCollection[c.id].orEmpty()
            CollectionCard(CollectionSnapshot(c, members), members.mapNotNull { active[it.clothingItemId] }
                .distinctBy { it.id }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }))
        }
    }
    fun sameContent(current: CollectionEntity, expected: CollectionEntity) = current.copy(
        serverRevision = expected.serverRevision, serverCreatedAt = expected.serverCreatedAt,
        serverUpdatedAt = expected.serverUpdatedAt) == expected
    fun sameLinks(current: List<CollectionItemEntity>, expected: List<CollectionItemEntity>): Boolean =
        current.map { Triple(it.id, it.collectionId, it.clothingItemId) }.toSet() ==
            expected.map { Triple(it.id, it.collectionId, it.clothingItemId) }.toSet() && current.size == expected.size
}
