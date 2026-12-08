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
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PlannerRepositoryTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private fun id()=UUID.randomUUID().toString()
    @Test fun planCrudProtectsOwnershipDatesAndDependentOutfitDeletion()=runBlocking {
        val owner=id(); val db=Room.inMemoryDatabaseBuilder(context,WardrobeDatabase::class.java).build()
        val repo=WardrobeRepository(db,owner); val dao=db.wardrobeDao()
        try {
            val c=repo.createCategory("Tops","top"); val item=repo.createItem(ClothingDraft(c.id,"Shirt"))
            val outfit=repo.saveOutfit(null,OutfitRules.add(OutfitDraft("Look"),item.id))
            val date=LocalDate.now().plusDays(3)
            val plan=repo.savePlan(null,PlanDraft(outfit.id,date,"Work"))
            assertEquals(plan,repo.plans.first().single()); assertNotNull(dao.pendingRecord(owner,"plan",plan.id))
            try { repo.savePlan(null,PlanDraft(outfit.id,date)); fail("Duplicate date") } catch(e:WardrobeFailure) { assertEquals(WardrobeIssue.PLAN_DATE_USED,e.issue) }
            try { repo.savePlan(null,PlanDraft(id(),date.plusDays(1))); fail("Foreign outfit") } catch(e:WardrobeFailure) { assertEquals(WardrobeIssue.OUTFIT_MISSING,e.issue) }
            val next=repo.savePlan(plan,PlanDraft(outfit.id,date.plusDays(1),"Changed"))
            assertEquals(plan.id,next.id); assertEquals("Changed",next.note)
            try { repo.deletePlan(plan); fail("Stale delete") } catch(e:WardrobeFailure) { assertEquals(WardrobeIssue.STALE_PLAN,e.issue) }
            try { repo.deletePlan(next.copy(userId=id())); fail("Foreign plan") } catch(e:WardrobeFailure) { assertEquals(WardrobeIssue.PLAN_MISSING,e.issue) }
            repo.deletePlan(next); assertTrue(repo.plans.first().isEmpty()); assertNotNull(dao.findPlan(owner,next.id)?.deletedAt)
            assertEquals(1,repo.outfits.first().size)
            val another=repo.savePlan(null,PlanDraft(outfit.id,date))
            repo.deleteOutfit(OutfitSnapshot(outfit,dao.activeOutfitItems(owner,outfit.id)))
            assertNotNull(dao.findPlan(owner,another.id)?.deletedAt); assertTrue(repo.plans.first().isEmpty()); assertEquals(1,repo.items.first().size)
        } finally { repo.close() }
    }
    @Test fun migrationFromFourPreservesFeedbackCanvasAndOutbox()=runBlocking {
        val owner=id(); val cat=id(); val item=id(); val generation=id(); val collection=id(); val membership=id()
        val outfit=id(); val outfitLink=id()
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
                old.execSQL("CREATE TABLE IF NOT EXISTS `outfits` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `title` TEXT NOT NULL, `occasion` TEXT, `rating` INTEGER, `notes` TEXT, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`))")
                old.execSQL("CREATE TABLE IF NOT EXISTS `outfit_items` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `outfitId` TEXT NOT NULL, `clothingItemId` TEXT NOT NULL, `slot` TEXT NOT NULL, `slotPosition` INTEGER NOT NULL, `canvasX` REAL, `canvasY` REAL, `canvasScale` REAL, `canvasRotation` REAL, `canvasLayer` INTEGER, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`), FOREIGN KEY(`userId`, `outfitId`) REFERENCES `outfits`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION, FOREIGN KEY(`userId`, `clothingItemId`) REFERENCES `clothing_items`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION)")
                old.execSQL("CREATE INDEX IF NOT EXISTS `index_outfit_items_userId_outfitId` ON `outfit_items` (`userId`, `outfitId`)")
                old.execSQL("CREATE INDEX IF NOT EXISTS `index_outfit_items_userId_clothingItemId` ON `outfit_items` (`userId`, `clothingItemId`)")
                old.execSQL("INSERT INTO outfits(userId,id,title,rating,notes) VALUES(?,?,?,?,?)",arrayOf<Any>(owner,outfit,"Preserved look",5,"Keep this note"))
                old.execSQL("INSERT INTO outfit_items(userId,id,outfitId,clothingItemId,slot,slotPosition,canvasX,canvasY) VALUES(?,?,?,?,?,?,?,?)",arrayOf<Any>(owner,outfitLink,outfit,item,"top",0,0.25,0.75))
                old.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                old.execSQL("INSERT INTO room_master_table(id,identity_hash) VALUES(42, '187444768cd68e07137f78547e1a74b2')")
                old.version=4
            }
            val db=WardrobeDatabase.open(context,owner); val repo=WardrobeRepository(db,owner)
            try {
                assertEquals("Preserved shirt",repo.getItem(item).name)
                assertEquals(collection,repo.collections.first().single().id)
                assertEquals(membership,repo.memberships.first().single().id)
                assertEquals(generation,db.wardrobeDao().pendingRecord(owner,"item",item)?.generation)
                val saved=repo.outfits.first().single()
                assertEquals(5,saved.rating); assertEquals("Keep this note",saved.notes)
                assertEquals(0.25,db.wardrobeDao().activeOutfitItems(owner,outfit).single().canvasX!!,0.00001)
                assertTrue(repo.plans.first().isEmpty())
                val plan=repo.savePlan(null,PlanDraft(outfit,LocalDate.now().plusDays(1)))
                assertEquals(outfit,plan.outfitId)
            } finally { repo.close() }
        } finally { context.deleteDatabase(name) }
    }
}
