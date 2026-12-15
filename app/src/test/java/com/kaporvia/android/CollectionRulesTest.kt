package com.kaporvia.android

import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class CollectionRulesTest {
    private fun id() = UUID.randomUUID().toString()
    @Test fun validatesAndNormalizesDraft() {
        val garment = id()
        assertEquals(CollectionDraft("Summer", "Warm", setOf(garment)), CollectionRules.normalize(CollectionDraft(" Summer ", " Warm ", setOf(garment))))
        assertNull(CollectionRules.normalize(CollectionDraft("Empty", " ", emptySet())).season)
        for (draft in listOf(CollectionDraft(" ", null, emptySet()), CollectionDraft("a".repeat(101), null, emptySet()), CollectionDraft("Valid", "a".repeat(41), emptySet()), CollectionDraft("Valid", null, setOf("bad-id")))) {
            try { CollectionRules.normalize(draft); fail("Invalid draft accepted") } catch (_: WardrobeFailure) { }
        }
    }
    @Test fun countsOnlyActiveOwnedUniqueGarments() {
        val owner = id(); val foreign = id(); val category = id(); val c = CollectionEntity(owner,id(),"Summer")
        val a = ClothingItemEntity(owner,id(),category,"A shirt")
        val b = ClothingItemEntity(owner,id(),category,"B shirt",deletedAt="gone")
        val x = ClothingItemEntity(foreign,id(),category,"Other")
        val links = listOf(a,b,x,a).map { CollectionItemEntity(owner,id(),c.id,it.id) } + CollectionItemEntity(foreign,id(),c.id,a.id)
        val cards = CollectionRules.cards(owner,listOf(c,c.copy(id=id(),deletedAt="gone"),c.copy(userId=foreign)),links,listOf(a,b,x))
        assertEquals(1,cards.size); assertEquals(listOf(a),cards.single().items)
    }
    @Test fun staleComparisonIgnoresOnlyAcknowledgementMetadata() {
        val owner=id(); val c=CollectionEntity(owner,id(),"Summer")
        val m=CollectionItemEntity(owner,id(),c.id,id())
        assertTrue(CollectionRules.sameContent(c.copy(serverRevision=2),c))
        assertFalse(CollectionRules.sameContent(c.copy(title="Winter"),c))
        assertTrue(CollectionRules.sameLinks(listOf(m.copy(serverRevision=2)),listOf(m)))
        assertFalse(CollectionRules.sameLinks(listOf(m.copy(clothingItemId=id())),listOf(m)))
        assertFalse(CollectionRules.sameLinks(emptyList(),listOf(m)))
    }
}
