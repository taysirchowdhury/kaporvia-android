package com.kaporvia.android.data.local

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kaporvia.android.data.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OutfitFeedbackRepositoryTest {
    @Test fun feedbackPreservesLinksRejectsStaleAndForeignAndSurvivesCompositionEdit()=runBlocking {
        val owner=UUID.randomUUID().toString()
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,WardrobeDatabase::class.java).build()
        val repo=WardrobeRepository(db,owner)
        val dao=db.wardrobeDao()
        try {
            val category=repo.createCategory("Top","top")
            val item=repo.createItem(ClothingDraft(category.id,"Shirt"))
            val draft=OutfitRules.add(OutfitDraft("Original"),item.id)
            val outfit=repo.saveOutfit(null,draft)
            val links=dao.activeOutfitItems(owner,outfit.id)
            val snapshot=OutfitSnapshot(outfit,links)
            val rated=repo.saveOutfitFeedback(outfit,OutfitFeedback(5," Comfortable "))
            assertEquals(5,rated.rating); assertEquals("Comfortable",rated.notes)
            assertEquals(links,dao.activeOutfitItems(owner,outfit.id))
            assertNotNull(dao.pendingRecord(owner,"outfit",outfit.id))
            val pending=dao.pendingRecord(owner,"outfit",outfit.id)
            assertEquals(rated,repo.saveOutfitFeedback(rated,OutfitFeedback(5,"Comfortable")))
            assertEquals(pending,dao.pendingRecord(owner,"outfit",outfit.id))
            try { repo.saveOutfitFeedback(outfit,OutfitFeedback(1)); fail("Stale feedback accepted") }
            catch(e:WardrobeFailure) { assertEquals(WardrobeIssue.STALE_OUTFIT,e.issue) }
            try { repo.saveOutfitFeedback(rated.copy(userId=UUID.randomUUID().toString()),OutfitFeedback(1)); fail("Foreign feedback accepted") }
            catch(e:WardrobeFailure) { assertEquals(WardrobeIssue.OUTFIT_MISSING,e.issue) }
            val edited=repo.saveOutfit(snapshot,draft.copy(title="Updated"))
            assertEquals(5,edited.rating); assertEquals("Comfortable",edited.notes)
            val cleared=repo.saveOutfitFeedback(rated,OutfitFeedback())
            assertEquals("Updated",cleared.title); assertNull(cleared.rating); assertNull(cleared.notes)
            val card=OutfitLibraryRules.cards(owner,repo.outfits.first(),repo.outfitItems.first(),repo.items.first()).single()
            val duplicate=repo.saveOutfit(null,OutfitLibraryRules.duplicate(card,"(copy)"))
            assertNull(duplicate.rating); assertNull(duplicate.notes)
            repo.deleteOutfit(OutfitSnapshot(cleared,links))
            try { repo.saveOutfitFeedback(cleared,OutfitFeedback(3)); fail("Deleted outfit accepted") }
            catch(e:WardrobeFailure) { assertEquals(WardrobeIssue.OUTFIT_MISSING,e.issue) }
            assertEquals(1,repo.items.first().size)
        } finally { repo.close() }
    }
}
