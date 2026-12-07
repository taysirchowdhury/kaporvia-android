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
class RecommendationRepositoryTest {
    @Test fun recommendationUsesRoomGarmentsAndSavesOnlyOnExplicitAction()=runBlocking {
        val owner=UUID.randomUUID().toString()
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,WardrobeDatabase::class.java).build()
        val repo=WardrobeRepository(db,owner)
        try {
            for(slot in listOf("top","bottom","footwear")) {
                val c=repo.createCategory(slot,slot)
                repo.createItem(ClothingDraft(c.id,"Test $slot",occasion="Casual"))
            }
            val items=repo.items.first()
            val draft=RecommendationRules.generate(owner,items,repo.categories.first(),emptyList(),emptyList(),RecommendationFilter("Casual")).suggestions.single().draft("My suggested look")
            assertTrue(repo.outfits.first().isEmpty())
            val saved=repo.saveOutfit(null,draft)
            val links=db.wardrobeDao().activeOutfitItems(owner,saved.id)
            assertEquals(draft,OutfitRules.open(OutfitSnapshot(saved,links),items))
            assertEquals(items.map { it.id }.toSet(),links.map { it.clothingItemId }.toSet())
            assertEquals(3,repo.items.first().size)
        } finally { repo.close() }
    }
}
