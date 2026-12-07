package com.kaporvia.android

import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class RecommendationRulesTest {
    private fun id(n:Long)=UUID(0,n).toString()
    private val owner=id(1)
    private val foreign=id(2)
    private val cats=listOf(ClothingCategoryEntity(owner,id(10),"Tops","top"),ClothingCategoryEntity(owner,id(11),"Bottoms","bottom"),ClothingCategoryEntity(owner,id(12),"Shoes","footwear"))
    private fun item(n:Long,slot:Int,color:String="Blue",occasion:String?="Casual") = ClothingItemEntity(owner,id(n),cats[slot].id,"Piece $n",primaryColor=color,occasion=occasion)
    private val items=listOf(item(21,0),item(22,1,"Black"),item(23,2,"Brown"))
    private fun generate(list:List<ClothingItemEntity> = items,filter:RecommendationFilter=RecommendationFilter(),categories:List<ClothingCategoryEntity> = cats,collections:List<CollectionEntity> = emptyList(),links:List<CollectionItemEntity> = emptyList())=RecommendationRules.generate(owner,list,categories,collections,links,filter)
    @Test fun buildsValidStudioDraftFromRealPieces() {
        val draft=generate().suggestions.single().draft("Look")
        assertEquals(items.map { it.id },draft.placements.map { it.itemId })
        assertEquals(listOf(0,1,2),draft.placements.map { it.layer })
        assertEquals(draft,OutfitRules.normalize(draft))
    }
    @Test fun excludesForeignArchivedAndMissingCategories() {
        val result=generate(listOf(items[0],items[1],items[2].copy(userId=foreign),items[2].copy(deletedAt="archived")))
        assertEquals(listOf("footwear"),result.missingSlots)
        assertTrue(result.suggestions.isEmpty())
        assertEquals(listOf("top"),generate(categories=cats.drop(1)).missingSlots)
    }
    @Test fun occasionIsStrictCaseInsensitiveAndUnknownIsExcluded() {
        assertEquals(1,generate(filter=RecommendationFilter(" casual ")).suggestions.size)
        assertEquals(listOf("footwear"),generate(items.dropLast(1)+items.last().copy(occasion=null),RecommendationFilter("Casual")).missingSlots)
        assertTrue(generate(filter=RecommendationFilter("Formal")).suggestions.isEmpty())
        assertEquals(listOf("Casual"),RecommendationRules.occasions(owner,items+item(25,0,occasion="casual")+item(26,0,occasion="Private").copy(userId=foreign)))
    }
    @Test fun collectionUsesOnlyActiveOwnedLinks() {
        val col=CollectionEntity(owner,id(40),"Summer")
        val links=items.mapIndexed { i,it -> CollectionItemEntity(owner,id(50L+i),col.id,it.id) }
        val f=RecommendationFilter(collectionId=col.id)
        assertEquals(1,generate(filter=f,collections=listOf(col),links=links).suggestions.size)
        assertEquals(listOf("footwear"),generate(filter=f,collections=listOf(col),links=links.dropLast(1)+links.last().copy(deletedAt="archived")).missingSlots)
        assertTrue(generate(filter=f,collections=listOf(col.copy(userId=foreign)),links=links).suggestions.isEmpty())
        assertTrue(generate(filter=f,collections=listOf(col.copy(deletedAt="archived")),links=links).suggestions.isEmpty())
    }
    @Test fun colorHeuristicRanksNeutralPairsAheadOfUnrelatedColors() {
        val list=listOf(item(21,0,"Red"),item(22,1,"Green"),item(23,2,"Purple"),item(24,0,"White"))
        val result=generate(list).suggestions
        assertEquals(id(24),result.first().pieces.first().id)
        assertTrue(result.first().harmony>result.last().harmony)
    }
    @Test fun largeWardrobeProducesBoundedUniqueDeterministicResults() {
        val list=(0..2).flatMap { slot -> (1..30).map { n -> item(100L+slot*100+n,slot,"Blue") } }
        val a=generate(list).suggestions
        assertEquals(6,a.size)
        assertEquals(a,generate(list.reversed()).suggestions)
        assertEquals(6,a.map { it.pieces.map { p -> p.id } }.distinct().size)
    }
}
