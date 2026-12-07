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
class CollectionRepositoryTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun id() = UUID.randomUUID().toString()
    @Test fun collectionCrudPreservesClothingAndRejectsStaleOrForeignInputs() = runBlocking {
        val owner=id(); val db=Room.inMemoryDatabaseBuilder(context,WardrobeDatabase::class.java).build()
        val repo=WardrobeRepository(db,owner); val dao=db.wardrobeDao()
        try {
            val cat=repo.createCategory("Tops","top"); val item=repo.createItem(ClothingDraft(cat.id,"Shirt"))
            val first=repo.saveCollection(null,CollectionDraft("Summer","Summer",setOf(item.id)))
            val second=repo.saveCollection(null,CollectionDraft("Travel",null,setOf(item.id)))
            assertEquals(2,repo.memberships.first().size)
            suspend fun reject(issue: WardrobeIssue, block: suspend () -> Unit) {
                try { block(); fail("Expected $issue") } catch (e: WardrobeFailure) { assertEquals(issue,e.issue) }
            }
            reject(WardrobeIssue.DUPLICATE_COLLECTION) { repo.saveCollection(null,CollectionDraft(" summer ",null,emptySet())) }
            reject(WardrobeIssue.ITEM_MISSING) { repo.saveCollection(null,CollectionDraft("Foreign",null,setOf(id()))) }
            val snapshot=CollectionSnapshot(first,dao.activeMemberships(owner,first.id))
            val renamed=repo.saveCollection(snapshot,CollectionDraft("Summer edits","Summer",emptySet()))
            assertEquals(first.id,renamed.id); assertTrue(dao.activeMemberships(owner,first.id).isEmpty())
            reject(WardrobeIssue.STALE_COLLECTION) { repo.deleteCollection(snapshot) }
            repo.deleteCollection(CollectionSnapshot(renamed,emptyList()))
            assertEquals(listOf(second.id),repo.collections.first().map { it.id })
            assertEquals(item.id,repo.getItem(item.id).id)
            repo.deleteItem(item.id)
            assertTrue(dao.activeMemberships(owner,second.id).isEmpty())
            assertTrue(repo.items.first().isEmpty())
        } finally { repo.close() }
    }
    @Test fun migrationFromTwoPreservesDirtyRowsAndAddsCollectionTables() = runBlocking {
        val owner=id(); val cat=id(); val item=id(); val generation=id()
        val name=WardrobeDatabase.databaseName(owner)
        try {
            context.openOrCreateDatabase(name,0,null).use { old ->
                old.execSQL("CREATE TABLE `clothing_categories` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `slotKind` TEXT NOT NULL, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`))")
                old.execSQL("CREATE TABLE `clothing_items` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `name` TEXT NOT NULL, `primaryColor` TEXT, `colorHex` TEXT, `occasion` TEXT, `brand` TEXT, `notes` TEXT, `photoStoragePath` TEXT, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`), FOREIGN KEY(`userId`, `categoryId`) REFERENCES `clothing_categories`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION)")
                old.execSQL("CREATE INDEX `index_clothing_items_userId_categoryId` ON `clothing_items` (`userId`, `categoryId`)")
                old.execSQL("CREATE TABLE `wardrobe_outbox` (`userId` TEXT NOT NULL, `recordKind` TEXT NOT NULL, `recordId` TEXT NOT NULL, `generation` TEXT NOT NULL, `queuedAt` INTEGER NOT NULL, PRIMARY KEY(`userId`, `recordKind`, `recordId`))")
                old.execSQL("INSERT INTO clothing_categories(userId,id,name,slotKind) VALUES(?,?,?,?)",arrayOf(owner,cat,"Tops","top"))
                old.execSQL("INSERT INTO clothing_items(userId,id,categoryId,name) VALUES(?,?,?,?)",arrayOf(owner,item,cat,"Preserved shirt"))
                old.execSQL("INSERT INTO wardrobe_outbox(userId,recordKind,recordId,generation,queuedAt) VALUES(?,?,?,?,?)",arrayOf<Any>(owner,"item",item,generation,1L))
                old.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                old.execSQL("INSERT INTO room_master_table(id,identity_hash) VALUES(42, 'a5c339c99899a0dc4e79bbfebfcbb993')")
                old.version=2
            }
            val db=WardrobeDatabase.open(context,owner); val repo=WardrobeRepository(db,owner)
            try {
                assertEquals("Preserved shirt",repo.getItem(item).name)
                assertEquals(generation,db.wardrobeDao().pendingRecord(owner,"item",item)?.generation)
                assertTrue(repo.collections.first().isEmpty())
                repo.saveCollection(null,CollectionDraft("Summer",null,setOf(item)))
                assertEquals(1,repo.memberships.first().size)
            } finally { repo.close() }
        } finally { context.deleteDatabase(name) }
    }
}
