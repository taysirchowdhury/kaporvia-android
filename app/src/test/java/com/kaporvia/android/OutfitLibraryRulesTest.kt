package com.kaporvia.android

import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.*
import org.junit.Assert.*
import org.junit.Test

class OutfitLibraryRulesTest {
    private val owner="owner"
    private val shirt=ClothingItemEntity(owner,"shirt","cat","Blue Shirt")
    private val jeans=ClothingItemEntity(owner,"jeans","cat","Black Jeans")
    private val a=OutfitEntity(owner,"a","Evening")
    private val b=OutfitEntity(owner,"b","Casual")
    private fun link(id:String,outfit:String,item:String)=OutfitItemEntity(owner,id,outfit,item,"top",0)
    private val links=listOf(link("1","a","shirt").copy(canvasX=0.3,canvasY=0.4,canvasScale=1.5,canvasRotation=25.0,canvasLayer=0),link("2","a","jeans").copy(canvasLayer=1),link("3","b","jeans"))
    private fun cards(query:String="",sort:OutfitLibrarySort=OutfitLibrarySort.NAME_ASC)=OutfitLibraryRules.cards(owner,listOf(a,b),links,listOf(shirt,jeans),query,sort)
    @Test fun searchesTitlesAndGarmentNamesCaseInsensitively() {
        assertEquals(listOf("a"),cards("EVENING blue").map { it.snapshot.outfit.id })
        assertEquals(listOf("b","a"),cards("black jeans").map { it.snapshot.outfit.id })
        assertTrue(cards("missing").isEmpty()); assertTrue(cards(".*").isEmpty())
    }
    @Test fun sortsByNameAndPieceCountWithDeterministicTies() {
        assertEquals(listOf("b","a"),cards().map { it.snapshot.outfit.id })
        assertEquals(listOf("a","b"),cards(sort=OutfitLibrarySort.NAME_DESC).map { it.snapshot.outfit.id })
        assertEquals(listOf("a","b"),cards(sort=OutfitLibrarySort.MOST_PIECES).map { it.snapshot.outfit.id })
        assertEquals(listOf("b","a"),cards(sort=OutfitLibrarySort.FEWEST_PIECES).map { it.snapshot.outfit.id })
        assertEquals(listOf("a","b"),OutfitLibraryRules.cards(owner,listOf(b.copy(title="Evening"),a),emptyList(),emptyList()).map { it.snapshot.outfit.id })
    }
    @Test fun excludesForeignAndArchivedRecordsAndDuplicateLinks() {
        val rows=OutfitLibraryRules.cards(owner,listOf(a,b.copy(deletedAt="deleted"),a.copy(userId="foreign",id="f")),
            links+listOf(link("4","a","shirt"),link("5","a","foreign"),link("6","a","archived"),link("7","a","tombstone").copy(deletedAt="deleted")),
            listOf(shirt,jeans.copy(deletedAt="deleted"),shirt.copy(id="foreign",userId="foreign"),shirt.copy(id="archived",deletedAt="deleted"),shirt.copy(id="tombstone")))
        assertEquals(1,rows.size); assertEquals(listOf("shirt"),rows.single().pieces.map { it.id })
        assertEquals(1,rows.single().draft.placements.size)
    }
    @Test fun duplicatePreservesGeometryWithoutChangingOriginal() {
        val original=cards("Evening").single()
        val copy=OutfitLibraryRules.duplicate(original,"(copy)")
        assertEquals("Evening (copy)",copy.title); assertEquals(original.draft.placements,copy.placements)
        assertEquals("Evening",original.draft.title)
        assertEquals(25.0,copy.placements.first().rotation,0.0)
    }
    @Test fun emptyOutfitsRemainVisibleAndLongUnicodeTitleIsSafelyTruncated() {
        val title="😀".repeat(120)
        val card=OutfitLibraryRules.cards(owner,listOf(a.copy(title=title)),emptyList(),emptyList()).single()
        assertTrue(card.pieces.isEmpty())
        val copy=OutfitLibraryRules.duplicate(card,"(copy)")
        assertEquals(120,copy.title.codePointCount(0,copy.title.length))
        assertTrue(copy.title.endsWith(" (copy)")); assertEquals(copy.title,WardrobeRules.name(copy.title,120))
    }
}
