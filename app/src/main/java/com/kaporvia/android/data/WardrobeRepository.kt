package com.kaporvia.android.data

import android.content.Context
import androidx.room.withTransaction
import com.kaporvia.android.data.local.*
import com.kaporvia.android.data.photo.*
import java.time.Instant
import java.util.UUID

/** Local-only repository. Production caller must bind it to the authorized account and close on sign-out. */
internal class WardrobeRepository internal constructor(
    private val database: WardrobeDatabase,
    ownerId: String,
    private val photos: PhotoFiles? = null
) : AutoCloseable {
    private val owner = WardrobeRules.id(ownerId)
    private val dao = database.wardrobeDao()
    val categories = dao.observeCategories(owner)
    val items = dao.observeItems(owner)
    val collections = dao.observeCollections(owner)
    val memberships = dao.observeMemberships(owner)
    val pendingCount = dao.observePendingCount(owner)

    private fun newId() = UUID.randomUUID().toString()
    private suspend fun mark(kind: String, id: String) {
        dao.putPending(PendingMutation(owner, kind, id, newId(), System.currentTimeMillis()))
    }
    private suspend fun category(id: String): ClothingCategoryEntity =
        dao.findCategory(owner, WardrobeRules.id(id))?.takeIf { it.deletedAt == null }
            ?: throw WardrobeFailure(WardrobeIssue.CATEGORY_MISSING)
    private suspend fun item(id: String): ClothingItemEntity =
        dao.findItem(owner, WardrobeRules.id(id))?.takeIf { it.deletedAt == null }
            ?: throw WardrobeFailure(WardrobeIssue.ITEM_MISSING)
    private suspend fun uniqueCategory(name: String, except: String? = null) {
        if (dao.activeCategories(owner).any { it.id != except && it.name.equals(name, ignoreCase = true) })
            throw WardrobeFailure(WardrobeIssue.DUPLICATE_CATEGORY)
    }
    suspend fun getItem(id: String) = item(id)
    suspend fun createCategory(name: String, slot: String): ClothingCategoryEntity = database.withTransaction {
        val clean = WardrobeRules.name(name, 60)
        uniqueCategory(clean)
        val category = ClothingCategoryEntity(owner, newId(), clean, WardrobeRules.slot(slot))
        dao.insertCategory(category)
        mark("category", category.id)
        category
    }
    private fun checkExpectedCategory(old: ClothingCategoryEntity, expected: ClothingCategoryEntity?) {
        if (expected != null && old.copy(serverRevision = expected.serverRevision,
                serverCreatedAt = expected.serverCreatedAt, serverUpdatedAt = expected.serverUpdatedAt) != expected)
            throw WardrobeFailure(WardrobeIssue.STALE_CATEGORY)
    }
    suspend fun updateCategory(id: String, name: String, slot: String, expected: ClothingCategoryEntity? = null): ClothingCategoryEntity = database.withTransaction {
        val old = category(id)
        checkExpectedCategory(old, expected)
        val clean = WardrobeRules.name(name, 60)
        uniqueCategory(clean, old.id)
        val next = old.copy(name = clean, slotKind = WardrobeRules.slot(slot))
        if (next != old) {
            check(dao.updateCategory(next) == 1)
            mark("category", next.id)
        }
        next
    }
    suspend fun deleteCategory(id: String, expected: ClothingCategoryEntity? = null): Unit = database.withTransaction {
        val old = category(id)
        checkExpectedCategory(old, expected)
        if (dao.activeItemCount(owner, old.id) != 0) throw WardrobeFailure(WardrobeIssue.CATEGORY_IN_USE)
        check(dao.updateCategory(old.copy(deletedAt = Instant.now().toString())) == 1)
        mark("category", old.id)
    }
    private fun photo(id: String, old: String?, change: PhotoChange): String? = when(change) {
        PhotoChange.Keep -> old
        PhotoChange.Remove -> null
        is PhotoChange.Replace -> requireNotNull(photos).storeNew(owner,id,change.bytes)
    }
    suspend fun createItem(draft: ClothingDraft, change: PhotoChange = PhotoChange.Keep): ClothingItemEntity = database.withTransaction {
        val d = WardrobeRules.clothing(draft)
        category(d.categoryId)
        val id = newId()
        val next = ClothingItemEntity(owner, id, d.categoryId, d.name,
            d.primaryColor, d.colorHex, d.occasion, d.brand, d.notes, photoStoragePath = photo(id,null,change))
        dao.insertItem(next)
        mark("item", next.id)
        next
    }
    // A background pull must not silently overwrite changes from a stale editor.
    private fun checkExpected(old: ClothingItemEntity, expected: ClothingItemEntity?) {
        if (expected != null && old.copy(serverRevision = expected.serverRevision,
                serverCreatedAt = expected.serverCreatedAt, serverUpdatedAt = expected.serverUpdatedAt) != expected)
            throw WardrobeFailure(WardrobeIssue.STALE_ITEM)
    }
    suspend fun updateItem(id: String, draft: ClothingDraft, expected: ClothingItemEntity? = null, change: PhotoChange = PhotoChange.Keep): ClothingItemEntity = database.withTransaction {
        val old = item(id)
        checkExpected(old, expected)
        val d = WardrobeRules.clothing(draft)
        category(d.categoryId)
        val next = old.copy(categoryId = d.categoryId, name = d.name, primaryColor = d.primaryColor,
            colorHex = d.colorHex, occasion = d.occasion, brand = d.brand, notes = d.notes,
            photoStoragePath = photo(old.id,old.photoStoragePath,change))
        if (next != old) {
            check(dao.updateItem(next) == 1)
            mark("item", next.id)
        }
        next
    }
    suspend fun deleteItem(id: String, expected: ClothingItemEntity? = null): Unit = database.withTransaction {
        val old = item(id)
        checkExpected(old, expected)
        check(dao.updateItem(old.copy(deletedAt = Instant.now().toString(), photoStoragePath = null)) == 1)
        mark("item", old.id)
        // Keep the garment tombstone and archive its active collection links atomically.
        for (link in dao.membershipsOfItem(owner, old.id)) archiveLink(link)
    }
    private suspend fun archiveLink(link: CollectionItemEntity) {
        dao.upsertMembership(link.copy(deletedAt = Instant.now().toString()))
        mark("collection_item", link.id)
    }
    private suspend fun checkCollection(expected: CollectionSnapshot): CollectionEntity {
        val old = dao.findCollection(owner, WardrobeRules.id(expected.collection.id))?.takeIf { it.deletedAt == null }
            ?: throw WardrobeFailure(WardrobeIssue.COLLECTION_MISSING)
        if (!CollectionRules.sameContent(old, expected.collection) ||
            !CollectionRules.sameLinks(dao.activeMemberships(owner, old.id), expected.links))
            throw WardrobeFailure(WardrobeIssue.STALE_COLLECTION)
        return old
    }
    suspend fun saveCollection(expected: CollectionSnapshot?, draft: CollectionDraft): CollectionEntity = database.withTransaction {
        val d = CollectionRules.normalize(draft)
        val old = expected?.let { checkCollection(it) }
        if (dao.activeCollections(owner).any { it.id != old?.id && it.title.equals(d.title, ignoreCase = true) })
            throw WardrobeFailure(WardrobeIssue.DUPLICATE_COLLECTION)
        for (id in d.itemIds) item(id)
        val next = old?.copy(title = d.title, seasonLabel = d.season) ?: CollectionEntity(owner, newId(), d.title, d.season)
        if (next != old) { dao.upsertCollection(next); mark("collection", next.id) }
        val existing = dao.activeMemberships(owner, next.id)
        for (link in existing) if (link.clothingItemId !in d.itemIds) archiveLink(link)
        val added = d.itemIds - existing.map { it.clothingItemId }.toSet()
        for (id in added) {
            val link = CollectionItemEntity(owner, newId(), next.id, id)
            dao.upsertMembership(link)
            mark("collection_item", link.id)
        }
        next
    }
    suspend fun deleteCollection(expected: CollectionSnapshot): Unit = database.withTransaction {
        val old = checkCollection(expected)
        for (link in dao.activeMemberships(owner, old.id)) archiveLink(link)
        dao.upsertCollection(old.copy(deletedAt = Instant.now().toString()))
        mark("collection", old.id)
    }
    override fun close() = database.close()

    companion object {
        fun open(context: Context, authorizedOwner: String): WardrobeRepository =
            WardrobeRepository(WardrobeDatabase.open(context, WardrobeRules.id(authorizedOwner)), authorizedOwner, PhotoFiles(context))
    }
}
