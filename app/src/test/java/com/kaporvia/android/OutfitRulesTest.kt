package com.kaporvia.android

import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class OutfitRulesTest {
    private fun id()=UUID.randomUUID().toString()
    @Test fun validatesAndRoundsServerPrecision() {
        val garment=id()
        val normalized=OutfitRules.normalize(OutfitDraft("  My look  ",listOf(OutfitPlacement(garment,0.123456789,0.3,1.234567,-12.345,5))))
        assertEquals("My look",normalized.title)
        val p=normalized.placements.single()
        assertEquals(OutfitPlacement(garment,0.123457,0.3,1.2346,-12.35,0),p)
        val invalid=listOf(OutfitDraft("Look",emptyList()),OutfitDraft("Look",listOf(p,p)),
            OutfitDraft("Look",listOf(p.copy(x=Double.NaN))),OutfitDraft("Look",listOf(p.copy(scale=5.1))),
            OutfitDraft("Look",listOf(p.copy(rotation=181.0))),OutfitDraft("Look",listOf(p.copy(y=-0.1))))
        for (draft in invalid) {
            try { OutfitRules.normalize(draft); fail("Expected validation failure") }
            catch (_: WardrobeFailure) { }
        }
    }
    @Test fun transformClampsAndLayersRemainDeterministic() {
        val a=id(); val b=id(); val c=id()
        val draft=OutfitRules.add(OutfitRules.add(OutfitRules.add(OutfitDraft("Look"),a),b),c)
        assertEquals(draft,OutfitRules.add(draft,b))
        val moved=OutfitRules.transform(draft,a,dx=4.0,dy=-4.0,scaleFactor=100.0,angle=375.0)
        val p=moved.placements.first { it.itemId==a }
        assertEquals(OutfitPlacement(a,1.0,0.0,5.0,15.0,0),p)
        val order=OutfitRules.layer(moved,a,1)
        assertEquals(listOf(b,a,c),order.placements.map { it.itemId })
        assertEquals(listOf(0,1,2),order.placements.map { it.layer })
        assertEquals(order,OutfitRules.layer(order,c,1))
        val max=(1..OutfitRules.MAX_PIECES+1).fold(OutfitDraft("Look")) { state,_ -> OutfitRules.add(state,id()) }
        assertEquals(OutfitRules.MAX_PIECES,max.placements.size)
    }
    @Test fun snapshotsExcludeForeignAndArchivedGarments() {
        val owner=id(); val foreign=id(); val outfit=OutfitEntity(owner,id(),"Look")
        val first=ClothingItemEntity(owner,id(),id(),"Shirt")
        val deleted=ClothingItemEntity(owner,id(),id(),"Old shirt",deletedAt="archived")
        val other=ClothingItemEntity(foreign,id(),id(),"Other")
        val links=listOf(first,deleted,other).mapIndexed { i,item -> OutfitItemEntity(owner,id(),outfit.id,item.id,"top",i,0.3,0.4,1.2,15.0,i) }
        val snapshots=OutfitRules.snapshots(owner,listOf(outfit,OutfitEntity(foreign,id(),"Foreign"),outfit.copy(id=id(),deletedAt="archived")),links)
        assertEquals(1,snapshots.size)
        assertEquals(listOf(OutfitPlacement(first.id,0.3,0.4,1.2,15.0,0)),OutfitRules.open(snapshots.single(),listOf(first,deleted,other)).placements)
    }
    @Test fun staleComparisonChecksCanvasContentNotAckMetadata() {
        val owner=id(); val outfit=OutfitEntity(owner,id(),"Look")
        val link=OutfitItemEntity(owner,id(),outfit.id,id(),"top",0,0.2,0.3,1.0,0.0,0)
        assertTrue(OutfitRules.sameContent(outfit.copy(serverRevision=2),outfit))
        assertFalse(OutfitRules.sameContent(outfit.copy(title="Another"),outfit))
        assertTrue(OutfitRules.sameLinks(listOf(link.copy(serverRevision=3)),listOf(link)))
        assertFalse(OutfitRules.sameLinks(listOf(link.copy(canvasX=0.6)),listOf(link)))
    }
}
