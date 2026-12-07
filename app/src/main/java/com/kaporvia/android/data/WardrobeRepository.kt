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
    }
    override fun close() = database.close()

    companion object {
        fun open(context: Context, authorizedOwner: String): WardrobeRepository =
            WardrobeRepository(WardrobeDatabase.open(context, WardrobeRules.id(authorizedOwner)), authorizedOwner, PhotoFiles(context))
    }
}
