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
class OutfitRepositoryTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private fun id()=UUID.randomUUID().toString()
    @Test fun outfitCrudPreservesGarmentsAndStableSlotPositions()=runBlocking {
        val owner=id(); val db=Room.inMemoryDatabaseBuilder(context,WardrobeDatabase::class.java).build()
        val repo=WardrobeRepository(db,owner); val dao=db.wardrobeDao()
        try {
            val category=repo.createCategory("Tops","top")
            val shirt=repo.createItem(ClothingDraft(category.id,"Shirt"))
            val coat=repo.createItem(ClothingDraft(category.id,"Coat"))
            val draft=OutfitRules.add(OutfitRules.add(OutfitDraft("Look"),shirt.id),coat.id)
            val outfit=repo.saveOutfit(null,draft)
            val first=OutfitSnapshot(outfit,dao.activeOutfitItems(owner,outfit.id))
            assertEquals(setOf(0,1),first.links.map { it.slotPosition }.toSet())
            val moved=OutfitRules.layer(OutfitRules.transform(draft,shirt.id,dx=0.15,scaleFactor=1.5,angle=15.0),shirt.id,1)
            val edited=repo.saveOutfit(first,moved.copy(title="New look"))
            val links=dao.activeOutfitItems(owner,outfit.id)
            assertEquals(outfit.id,edited.id)
            assertEquals(first.links.associate { it.clothingItemId to (it.id to it.slotPosition) },links.associate { it.clothingItemId to (it.id to it.slotPosition) })
            assertEquals(OutfitRules.normalize(moved).placements,OutfitRules.open(OutfitSnapshot(edited,links),listOf(shirt,coat)).placements)
            try { repo.saveOutfit(first,draft); fail("Expected stale edit") } catch (e:WardrobeFailure) { assertEquals(WardrobeIssue.STALE_OUTFIT,e.issue) }
            try { repo.saveOutfit(null,OutfitRules.add(OutfitDraft("Foreign"),id())); fail("Expected missing garment") } catch(e:WardrobeFailure) { assertEquals(WardrobeIssue.ITEM_MISSING,e.issue) }
            repo.deleteOutfit(OutfitSnapshot(edited,links))
            assertTrue(repo.outfits.first().isEmpty()); assertEquals(2,repo.items.first().size)
            assertTrue(dao.activeOutfitItems(owner,outfit.id).isEmpty())
            val second=repo.saveOutfit(null,draft)
            repo.deleteItem(shirt.id)
            assertEquals(listOf(coat.id),dao.activeOutfitItems(owner,second.id).map { it.clothingItemId })
        } finally { repo.close() }
    }
    @Test fun migrationFromThreePreservesCollectionsAndOutbox()=runBlocking {
        val owner=id(); val cat=id(); val item=id(); val generation=id(); val collection=id(); val membership=id()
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
                old.execSQL("CREATE TABLE IF NOT EXISTS `seasonal_collections` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `title` TEXT NOT NULL, `seasonLabel` TEXT, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`))")
                old.execSQL("CREATE TABLE IF NOT EXISTS `collection_items` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `collectionId` TEXT NOT NULL, `clothingItemId` TEXT NOT NULL, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`), FOREIGN KEY(`userId`, `collectionId`) REFERENCES `seasonal_collections`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION, FOREIGN KEY(`userId`, `clothingItemId`) REFERENCES `clothing_items`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION)")
                old.execSQL("CREATE INDEX IF NOT EXISTS `index_collection_items_userId_collectionId` ON `collection_items` (`userId`, `collectionId`)")
                old.execSQL("CREATE INDEX IF NOT EXISTS `index_collection_items_userId_clothingItemId` ON `collection_items` (`userId`, `clothingItemId`)")
                old.execSQL("INSERT INTO seasonal_collections(userId,id,title) VALUES(?,?,?)",arrayOf(owner,collection,"Preserved collection"))
                old.execSQL("INSERT INTO collection_items(userId,id,collectionId,clothingItemId) VALUES(?,?,?,?)",arrayOf(owner,membership,collection,item))
                old.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                old.execSQL("INSERT INTO room_master_table(id,identity_hash) VALUES(42, '36d23f468279d5613ba5fa83989fd362')")
                old.version=3
            }
            val db=WardrobeDatabase.open(context,owner); val repo=WardrobeRepository(db,owner)
            try {
                assertEquals("Preserved shirt",repo.getItem(item).name)
                assertEquals(collection,repo.collections.first().single().id)
                assertEquals(membership,repo.memberships.first().single().id)
                assertEquals(generation,db.wardrobeDao().pendingRecord(owner,"item",item)?.generation)
                assertTrue(repo.outfits.first().isEmpty())
                val saved=repo.saveOutfit(null,OutfitRules.add(OutfitDraft("Look"),item))
                assertEquals(item,db.wardrobeDao().activeOutfitItems(owner,saved.id).single().clothingItemId)
            } finally { repo.close() }
        } finally { context.deleteDatabase(name) }
    }
}
