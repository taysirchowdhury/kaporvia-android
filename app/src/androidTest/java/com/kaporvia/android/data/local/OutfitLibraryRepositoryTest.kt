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
class OutfitLibraryRepositoryTest {
    @Test fun libraryCopyUsesNewIdsAndDeletePreservesOtherOutfitAndGarments()=runBlocking {
        val owner=UUID.randomUUID().toString()
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,WardrobeDatabase::class.java).build()
        val repo=WardrobeRepository(db,owner)
        try {
            val cat=repo.createCategory("Tops","top")
            val first=repo.createItem(ClothingDraft(cat.id,"Blue shirt"))
            val second=repo.createItem(ClothingDraft(cat.id,"White shirt"))
            val draft=OutfitRules.transform(OutfitRules.add(OutfitRules.add(OutfitDraft("Original"),first.id),second.id),first.id,0.1,0.1,1.25,30.0)
            val original=repo.saveOutfit(null,draft)
            fun cards(outfits:List<OutfitEntity>,links:List<OutfitItemEntity>,items:List<ClothingItemEntity>)=OutfitLibraryRules.cards(owner,outfits,links,items)
            val row=cards(repo.outfits.first(),repo.outfitItems.first(),repo.items.first()).single()
            val duplicate=OutfitLibraryRules.duplicate(row,"(copy)")
            assertEquals(1,repo.outfits.first().size)
            val saved=repo.saveOutfit(null,duplicate)
            assertTrue(saved.id!=original.id)
            val both=cards(repo.outfits.first(),repo.outfitItems.first(),repo.items.first())
            assertEquals(2,both.size); assertEquals(both[0].draft.placements,both[1].draft.placements)
            assertTrue(both[0].snapshot.links.map { it.id }.intersect(both[1].snapshot.links.map { it.id }.toSet()).isEmpty())
            repo.deleteOutfit(both.first { it.snapshot.outfit.id==original.id }.snapshot)
            val remaining=cards(repo.outfits.first(),repo.outfitItems.first(),repo.items.first()).single()
            assertEquals(saved.id,remaining.snapshot.outfit.id); assertEquals(2,repo.items.first().size)
            assertTrue(db.wardrobeDao().activeOutfitItems(owner,original.id).isEmpty())
            repo.deleteItem(first.id)
            assertEquals(listOf(second.id),cards(repo.outfits.first(),repo.outfitItems.first(),repo.items.first()).single().pieces.map { it.id })
        } finally { repo.close() }
    }
}
