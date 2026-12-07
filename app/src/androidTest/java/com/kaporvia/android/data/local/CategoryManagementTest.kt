package com.kaporvia.android.data.local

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
class CategoryManagementTest {
    @Test fun renamePreservesItemsAndRejectsStaleEdits() = runBlocking {
        val owner = UUID.randomUUID().toString()
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, WardrobeDatabase::class.java).build()
        val repo = WardrobeRepository(db, owner)
        try {
            val first = repo.createCategory("Shirts", "top")
            val item = repo.createItem(ClothingDraft(first.id, "Shirt"))
            val renamed = repo.updateCategory(first.id, "Tops", "top", first)
            assertEquals(first.id, renamed.id)
            assertEquals(first.id, repo.getItem(item.id).categoryId)
            try { repo.updateCategory(first.id, "Wrong", "top", first); fail("Expected stale edit") }
            catch (e: WardrobeFailure) { assertEquals(WardrobeIssue.STALE_CATEGORY, e.issue) }
            try { repo.deleteCategory(first.id, renamed); fail("Expected in-use category") }
            catch (e: WardrobeFailure) { assertEquals(WardrobeIssue.CATEGORY_IN_USE, e.issue) }
            repo.deleteItem(item.id)
            repo.deleteCategory(first.id, renamed)
            assertTrue(repo.categories.first().isEmpty())
            assertNotNull(db.wardrobeDao().findCategory(owner, first.id)?.deletedAt)
            assertEquals(2, repo.pendingCount.first())
        } finally { repo.close() }
    }
}
