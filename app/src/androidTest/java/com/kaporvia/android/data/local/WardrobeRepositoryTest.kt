package com.kaporvia.android.data.local

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kaporvia.android.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WardrobeRepositoryTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun id() = UUID.randomUUID().toString()
    private suspend fun rejected(issue: WardrobeIssue, block: suspend () -> Unit) {
        try { block(); fail("Expected $issue") }
        catch (e: WardrobeFailure) { assertEquals(issue, e.issue) }
    }
    @Test fun crudCoalescesDurableMutations() = runBlocking {
        val owner = id()
        val name = WardrobeDatabase.databaseName(owner)
        try {
            val db = WardrobeDatabase.open(context, owner)
            val repo = WardrobeRepository(db, owner)
            val itemId: String
            try {
                val category = repo.createCategory(" Test tops ", "top")
                val item = repo.createItem(ClothingDraft(category.id, "Test shirt"))
                itemId = item.id
                val before = db.wardrobeDao().pending(owner).single { it.recordId == itemId }.generation
                val updated = repo.updateItem(item.id, ClothingDraft(category.id, "Renamed shirt", colorHex = "#112233"))
                assertEquals("Renamed shirt", updated.name)
                assertNotEquals(before, db.wardrobeDao().pending(owner).single { it.recordId == itemId }.generation)
                assertEquals(2, repo.pendingCount.first())
                repo.deleteItem(itemId)
                assertTrue(repo.items.first().isEmpty())
                assertNotNull(db.wardrobeDao().findItem(owner, itemId)?.deletedAt)
            } finally { repo.close() }
            val reopened = WardrobeDatabase.open(context, owner)
            try {
                assertEquals(2, reopened.wardrobeDao().pending(owner).size)
                assertNotNull(reopened.wardrobeDao().findItem(owner, itemId)?.deletedAt)
            } finally { reopened.close() }
        } finally { context.deleteDatabase(name) }
    }
    @Test fun rejectsDuplicateAndInUseCategories() = runBlocking {
        val owner = id()
        val db = Room.inMemoryDatabaseBuilder(context, WardrobeDatabase::class.java).build()
        val repo = WardrobeRepository(db, owner)
        try {
            val category = repo.createCategory("Tops", "top")
            rejected(WardrobeIssue.DUPLICATE_CATEGORY) { repo.createCategory(" tops ", "top") }
            val item = repo.createItem(ClothingDraft(category.id, "Shirt"))
            rejected(WardrobeIssue.CATEGORY_IN_USE) { repo.deleteCategory(category.id) }
            repo.deleteItem(item.id)
            repo.deleteCategory(category.id)
            assertTrue(repo.categories.first().isEmpty())
            rejected(WardrobeIssue.CATEGORY_MISSING) { repo.createItem(ClothingDraft(category.id, "Shirt")) }
        } finally { repo.close() }
    }
    @Test fun ownerScopeRejectsForeignRecordsAndPreservesRevision() = runBlocking {
        val owner = id()
        val other = id()
        val db = Room.inMemoryDatabaseBuilder(context, WardrobeDatabase::class.java).build()
        val repo = WardrobeRepository(db, owner)
        try {
            val foreign = ClothingCategoryEntity(other, id(), "Foreign", "top")
            db.wardrobeDao().insertCategory(foreign)
            rejected(WardrobeIssue.CATEGORY_MISSING) { repo.createItem(ClothingDraft(foreign.id, "Shirt")) }
            val category = repo.createCategory("Tops", "top")
            val item = ClothingItemEntity(owner, id(), category.id, "Shirt", serverRevision = 4)
            db.wardrobeDao().insertItem(item)
            val next = repo.updateItem(item.id, ClothingDraft(category.id, "New shirt"))
            assertEquals(4, next.serverRevision)
            assertTrue(db.wardrobeDao().pending(other).isEmpty())
            assertEquals(1, repo.categories.first().size)
        } finally { repo.close() }
    }
    @Test fun outboxFailureRollsBackDataWrite() = runBlocking {
        val owner = id()
        val db = Room.inMemoryDatabaseBuilder(context, WardrobeDatabase::class.java).build()
        val repo = WardrobeRepository(db, owner)
        try {
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_queue BEFORE INSERT ON wardrobe_outbox BEGIN SELECT RAISE(ABORT, 'test rollback'); END")
            try { repo.createCategory("Tops", "top"); fail("Expected queue failure") }
            catch (_: SQLiteConstraintException) { }
            assertTrue(repo.categories.first().isEmpty())
            assertEquals(0, repo.pendingCount.first())
        } finally { repo.close() }
    }
    @Test fun versionOneMigrationPreservesRecordsAndQueuesUnsyncedRows() = runBlocking {
        val owner = id()
        val category = id()
        val item = id()
        val filename = WardrobeDatabase.databaseName(owner)
        try {
            // Exact v1 table definitions and identity from the committed Room schema export.
            context.openOrCreateDatabase(filename, 0, null).use { v1 ->
                v1.execSQL("CREATE TABLE IF NOT EXISTS `clothing_categories` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `slotKind` TEXT NOT NULL, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`))")
                v1.execSQL("CREATE TABLE IF NOT EXISTS `clothing_items` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `name` TEXT NOT NULL, `primaryColor` TEXT, `colorHex` TEXT, `occasion` TEXT, `brand` TEXT, `notes` TEXT, `photoStoragePath` TEXT, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`), FOREIGN KEY(`userId`, `categoryId`) REFERENCES `clothing_categories`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
                v1.execSQL("CREATE INDEX IF NOT EXISTS `index_clothing_items_userId_categoryId` ON `clothing_items` (`userId`, `categoryId`)")
                v1.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                v1.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '4cb0b3683adcfa8be5dfa3149ee4e58a')")
                v1.execSQL("INSERT INTO clothing_categories (userId,id,name,slotKind,serverRevision) VALUES(?,?,?,?,?)", arrayOf<Any>(owner,category,"Tops","top",3))
                v1.execSQL("INSERT INTO clothing_items (userId,id,categoryId,name) VALUES(?,?,?,?)", arrayOf(owner,item,category,"Shirt"))
                v1.version = 1
            }
            val migrated = WardrobeDatabase.open(context, owner)
            try {
                val dao = migrated.wardrobeDao()
                assertEquals("Shirt", dao.findItem(owner,item)?.name)
                assertEquals(3, dao.findCategory(owner,category)?.serverRevision)
                assertEquals(listOf(item), dao.pending(owner).map { it.recordId })
            } finally { migrated.close() }
        } finally { context.deleteDatabase(filename) }
    }
}
