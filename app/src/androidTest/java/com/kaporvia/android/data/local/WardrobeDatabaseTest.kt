package com.kaporvia.android.data.local

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WardrobeDatabaseTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun id() = UUID.randomUUID().toString()
    private suspend fun <T> using(db: WardrobeDatabase, block: suspend (WardrobeDatabase) -> T): T =
        try { block(db) } finally { db.close() }

    @Test fun recordsPersistAcrossDatabaseReopen() = runBlocking {
        val owner = id()
        val category = ClothingCategoryEntity(owner, id(), "Test tops", "top")
        val item = ClothingItemEntity(owner, id(), category.id, "Test shirt")
        try {
            using(WardrobeDatabase.open(context, owner)) { db ->
                db.wardrobeDao().insertCategory(category)
                db.wardrobeDao().insertItem(item)
            }
            using(WardrobeDatabase.open(context, owner)) { db ->
                val dao = db.wardrobeDao()
                assertEquals(item, dao.findItem(owner, item.id))
                assertEquals(listOf(item), dao.observeItems(owner).first())
                assertEquals(1, dao.updateItem(item.copy(name = "Renamed test shirt")))
                assertEquals("Renamed test shirt", dao.findItem(owner, item.id)?.name)
            }
        } finally { context.deleteDatabase(WardrobeDatabase.databaseName(owner)) }
    }

    @Test fun tombstonesRetainedButNotDisplayed() = runBlocking {
        using(Room.inMemoryDatabaseBuilder(context, WardrobeDatabase::class.java).build()) { db ->
            val owner = id()
            val category = ClothingCategoryEntity(owner, id(), "Test tops", "top")
            val item = ClothingItemEntity(owner, id(), category.id, "Test shirt")
            val dao = db.wardrobeDao()
            dao.insertCategory(category)
            dao.insertItem(item)
            val deleted = item.copy(deletedAt = "2026-01-01T00:00:00Z")
            assertEquals(1, dao.updateItem(deleted))
            assertTrue(dao.observeItems(owner).first().isEmpty())
            assertEquals(deleted, dao.findItem(owner, item.id))
        }
    }

    @Test fun ownerQueriesAndForeignKeysPreventCrossOwnerReferences() = runBlocking {
        using(Room.inMemoryDatabaseBuilder(context, WardrobeDatabase::class.java).build()) { db ->
            val owner = id()
            val other = id()
            val category = ClothingCategoryEntity(owner, id(), "Test tops", "top")
            val item = ClothingItemEntity(owner, id(), category.id, "Test shirt")
            val dao = db.wardrobeDao()
            dao.insertCategory(category)
            dao.insertItem(item)
            assertNull(dao.findItem(other, item.id))
            assertTrue(dao.observeItems(other).first().isEmpty())
            assertTrue(dao.observeCategories(other).first().isEmpty())
            try {
                dao.insertItem(item.copy(userId = other, id = id()))
                fail("Cross-owner category reference was accepted")
            } catch (_: SQLiteConstraintException) { }
            assertNotEquals(WardrobeDatabase.databaseName(owner), WardrobeDatabase.databaseName(other))
        }
    }
}
