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
class PackingRepositoryTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun id() = UUID.randomUUID().toString()
    private fun db() = Room.inMemoryDatabaseBuilder(context, WardrobeDatabase::class.java).build()
    private suspend fun rejected(issue: WardrobeIssue, block: suspend () -> Unit) {
        try { block(); fail("Expected $issue") } catch (e: WardrobeFailure) { assertEquals(issue,e.issue) }
    }
    @Test fun independentTripsAndIdempotentMembership() = runBlocking {
        val owner=id(); val database=db(); val repo=WardrobeRepository(database,owner)
        try {
            val category=repo.createCategory("Tops","top"); val garment=repo.createItem(ClothingDraft(category.id,"Shirt"))
            val a=repo.savePackingList(null,PackingDraft("Trip A")); val b=repo.savePackingList(null,PackingDraft("Trip B"))
            repo.addPackingItems(a.id,setOf(garment.id)); repo.addPackingItems(a.id,setOf(garment.id)); repo.addPackingItems(b.id,setOf(garment.id))
            val first=database.wardrobeDao().activePackingItems(owner,a.id).single(); val second=database.wardrobeDao().activePackingItems(owner,b.id).single()
            repo.setPacked(first,true)
            val packed=database.wardrobeDao().findPackingItem(owner,first.id)!!
            assertTrue(packed.isPacked); assertNotNull(packed.packedAt)
            assertFalse(database.wardrobeDao().findPackingItem(owner,second.id)!!.isPacked)
            repo.setPacked(packed,false)
            assertNull(database.wardrobeDao().findPackingItem(owner,first.id)!!.packedAt)
            repo.removePackingItem(database.wardrobeDao().findPackingItem(owner,first.id)!!)
            assertTrue(database.wardrobeDao().activePackingItems(owner,a.id).isEmpty())
            repo.addPackingItems(a.id,setOf(garment.id))
            assertNotEquals(first.id,database.wardrobeDao().activePackingItems(owner,a.id).single().id)
            assertNotNull(database.wardrobeDao().findPackingItem(owner,first.id)!!.deletedAt)
            assertEquals(garment,repo.getItem(garment.id))
        } finally { repo.close() }
    }
    @Test fun staleAndCrossOwnerEditorsRejectedAtomically() = runBlocking {
        val owner=id(); val database=db(); val repo=WardrobeRepository(database,owner); val other=WardrobeRepository(database,id())
        try {
            val category=repo.createCategory("Tops","top"); val garment=repo.createItem(ClothingDraft(category.id,"Shirt"))
            val trip=repo.savePackingList(null,PackingDraft("Trip"))
            rejected(WardrobeIssue.ITEM_MISSING) { repo.addPackingItems(trip.id,setOf(garment.id,id())) }
            assertTrue(repo.packingItems.first().isEmpty())
            rejected(WardrobeIssue.PACKING_MISSING) { other.addPackingItems(trip.id,setOf(garment.id)) }
            rejected(WardrobeIssue.PACKING_MISSING) { other.savePackingList(trip,PackingDraft("Wrong owner")) }
            val changed=repo.savePackingList(trip,PackingDraft("Renamed"))
            rejected(WardrobeIssue.PACKING_STALE) { repo.deletePackingList(trip) }
            repo.addPackingItems(changed.id,setOf(garment.id)); val entry=repo.packingItems.first().single()
            repo.setPacked(entry,true)
            rejected(WardrobeIssue.PACKING_STALE) { repo.removePackingItem(entry) }
            assertTrue(other.packingLists.first().isEmpty()); assertTrue(other.packingItems.first().isEmpty())
        } finally { repo.close() }
    }
    @Test fun tripAndGarmentDeletionArchiveLinksWithoutDeletingOtherRecords() = runBlocking {
        val owner=id(); val database=db(); val repo=WardrobeRepository(database,owner)
        try {
            val category=repo.createCategory("Tops","top"); val garment=repo.createItem(ClothingDraft(category.id,"Shirt"))
            val a=repo.savePackingList(null,PackingDraft("Trip A")); val b=repo.savePackingList(null,PackingDraft("Trip B"))
            repo.addPackingItems(a.id,setOf(garment.id)); repo.addPackingItems(b.id,setOf(garment.id))
            val entries=repo.packingItems.first()
            repo.deletePackingList(a)
            assertEquals(listOf(b),repo.packingLists.first()); assertEquals(garment,repo.getItem(garment.id))
            repo.deleteItem(garment.id)
            assertTrue(repo.packingItems.first().isEmpty()); assertEquals(listOf(b),repo.packingLists.first())
            for (entry in entries) {
                assertNotNull(database.wardrobeDao().findPackingItem(owner,entry.id)!!.deletedAt)
                assertNotNull(database.wardrobeDao().pendingRecord(owner,"packing_item",entry.id))
            }
        } finally { repo.close() }
    }
    @Test fun packingStatusPersistsAcrossReopen() = runBlocking {
        val owner=id()
        try {
            val db=WardrobeDatabase.open(context,owner)
            val tripId=WardrobeRepository(db,owner).use { repo ->
                val cat=repo.createCategory("Tops","top"); val item=repo.createItem(ClothingDraft(cat.id,"Shirt"))
                val trip=repo.savePackingList(null,PackingDraft("Trip")); repo.addPackingItems(trip.id,setOf(item.id)); repo.setPacked(repo.packingItems.first().single(),true); trip.id
            }
            WardrobeRepository(WardrobeDatabase.open(context,owner),owner).use { repo ->
                assertEquals(tripId,repo.packingLists.first().single().id)
                assertTrue(repo.packingItems.first().single().isPacked)
                assertNotNull(repo.packingItems.first().single().packedAt)
            }
        } finally { context.deleteDatabase(WardrobeDatabase.databaseName(owner)) }
    }
}
