package com.kaporvia.android.data.sync

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.*
import com.kaporvia.android.data.photo.*
import com.kaporvia.android.auth.ApiFailure
import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.SocketTimeoutException
import java.util.UUID

/** Fake transport for deterministic protocol tests; the production app only uses AuthenticatedWardrobeRemote. */
@RunWith(AndroidJUnit4::class)
class WardrobeSyncTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun id() = UUID.randomUUID().toString()
    private fun db() = Room.inMemoryDatabaseBuilder(context, WardrobeDatabase::class.java).build()
    private class Remote(private val owner: String) : WardrobeRemote {
        val tables = mutableMapOf<String, MutableMap<String, JSONObject>>()
        var afterWrite: (suspend (String, JSONObject) -> Unit)? = null
        var loseResponse = false
        var writes = 0
        private fun copy(row: JSONObject) = JSONObject(row.toString())
        override suspend fun verify(owner: String) { require(owner == this.owner) }
        override suspend fun request(owner: String, method: String, table: String, query: String, body: JSONObject?): JSONArray {
            require(owner == this.owner)
            val rows = tables.getOrPut(table) { mutableMapOf() }
            val params = query.split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
            val idFilter = params["id"]
            if (method != "POST") require(params["user_id"] == "eq.$owner")
            if (method == "GET") {
                val result = rows.values.filter { row ->
                    when {
                        idFilter == null -> true
                        idFilter.startsWith("eq.") -> row.getString("id") == idFilter.removePrefix("eq.")
                        idFilter.startsWith("gt.") -> row.getString("id") > idFilter.removePrefix("gt.")
                        else -> false
                    }
                }.sortedBy { it.getString("id") }.take(params["limit"]?.toIntOrNull() ?: Int.MAX_VALUE)
                return JSONArray().apply { result.forEach { put(copy(it)) } }
            }
            val input = requireNotNull(body)
            val row = if (method == "POST") {
                require(input.getString("user_id") == owner)
                require(!rows.containsKey(input.getString("id")))
                copy(input).put("revision", 1).put("created_at", "2026-01-01T00:00:00+00:00")
            } else {
                require(method == "PATCH" && idFilter?.startsWith("eq.") == true)
                val previous = rows[requireNotNull(idFilter).removePrefix("eq.")] ?: return JSONArray()
                if (params["revision"] != "eq.${previous.getInt("revision")}") return JSONArray()
                copy(previous).apply { input.keys().forEach { key -> put(key, input.get(key)) } }
                    .put("revision", previous.getInt("revision") + 1)
            }
            if (table=="outfit_items" && row.isNull("deleted_at")) {
                require(rows.values.none { old -> old.getString("id")!=row.getString("id") && old.isNull("deleted_at") &&
                    old.getString("outfit_id")==row.getString("outfit_id") && (old.getString("clothing_item_id")==row.getString("clothing_item_id") ||
                        (old.getString("slot")==row.getString("slot") && old.getInt("slot_position")==row.getInt("slot_position"))) })
            }
            if (table=="packing_items") {
                require(row.getBoolean("is_packed") == !row.isNull("packed_at"))
                require(tables["packing_lists"]?.containsKey(row.getString("packing_list_id")) == true)
                require(tables["clothing_items"]?.containsKey(row.getString("clothing_item_id")) == true)
                if (row.isNull("deleted_at") && rows.values.any { old -> old.getString("id")!=row.getString("id") && old.isNull("deleted_at") &&
                    old.getString("packing_list_id")==row.getString("packing_list_id") && old.getString("clothing_item_id")==row.getString("clothing_item_id") }) throw ApiFailure(409,"23505")
            }
            row.put("updated_at", "2026-01-01T00:00:00+00:00")
            rows[row.getString("id")] = row
            writes++
            afterWrite?.invoke(table, copy(row))
            if (loseResponse) { loseResponse = false; throw SocketTimeoutException("Test: response lost") }
            return JSONArray().put(copy(row))
        }
    }
    @Test fun uploadUpdateDeleteAndPull() = runBlocking {
        val owner = id(); val remote = Remote(owner); val database = db(); val second = db()
        val repo = WardrobeRepository(database, owner)
        try {
            val cat = repo.createCategory("Tops", "top")
            val item = repo.createItem(ClothingDraft(cat.id,"Shirt", primaryColor = "White"))
            val sync = WardrobeSync(remote, database, owner)
            assertTrue(sync.run())
            assertEquals(0, repo.pendingCount.first())
            assertEquals(1, database.wardrobeDao().findItem(owner,item.id)?.serverRevision)
            assertTrue(WardrobeSync(remote, second, owner).run())
            assertEquals("Shirt", second.wardrobeDao().findItem(owner,item.id)?.name)
            repo.updateItem(item.id,ClothingDraft(cat.id,"Linen shirt"))
            assertTrue(sync.run())
            assertEquals(2, database.wardrobeDao().findItem(owner,item.id)?.serverRevision)
            repo.deleteItem(item.id)
            assertTrue(sync.run())
            assertEquals(0,repo.pendingCount.first())
            assertFalse(remote.tables.getValue("clothing_items").getValue(item.id).isNull("deleted_at"))
            assertTrue(WardrobeSync(remote,second,owner).run())
            assertTrue(second.wardrobeDao().observeItems(owner).first().isEmpty())
        } finally { repo.close(); second.close() }
    }
    @Test fun conflictKeepsLocalChangeAndRemoteVersion() = runBlocking {
        val owner = id(); val remote = Remote(owner); val database = db(); val repo = WardrobeRepository(database,owner)
        try {
            val cat = repo.createCategory("Tops","top")
            val item = repo.createItem(ClothingDraft(cat.id,"Original"))
            val sync = WardrobeSync(remote,database,owner)
            assertTrue(sync.run())
            remote.tables.getValue("clothing_items").getValue(item.id).put("name","Cloud edit").put("revision",2)
            repo.updateItem(item.id,ClothingDraft(cat.id,"Local edit"))
            assertFalse(sync.run())
            assertEquals("Local edit",repo.getItem(item.id).name)
            assertEquals("Cloud edit",remote.tables.getValue("clothing_items").getValue(item.id).getString("name"))
            assertEquals(1,repo.pendingCount.first())
        } finally { repo.close() }
    }
    @Test fun laterGenerationSurvivesAcknowledgement() = runBlocking {
        val owner = id(); val remote = Remote(owner); val database = db(); val repo = WardrobeRepository(database,owner)
        try {
            val cat = repo.createCategory("Tops","top")
            val item = repo.createItem(ClothingDraft(cat.id,"First"))
            remote.afterWrite = { table, _ ->
                if (table == "clothing_items") {
                    remote.afterWrite = null
                    repo.updateItem(item.id,ClothingDraft(cat.id,"Second"))
                }
            }
            val sync = WardrobeSync(remote,database,owner)
            assertTrue(sync.run())
            assertEquals("Second",repo.getItem(item.id).name)
            assertEquals(1,repo.getItem(item.id).serverRevision)
            assertEquals(1,repo.pendingCount.first())
            assertTrue(sync.run())
            assertEquals(0,repo.pendingCount.first())
            assertEquals("Second",remote.tables.getValue("clothing_items").getValue(item.id).getString("name"))
        } finally { repo.close() }
    }
    @Test fun lostResponseDoesNotInsertAgain() = runBlocking {
        val owner = id(); val remote = Remote(owner); val database = db(); val repo = WardrobeRepository(database,owner)
        try {
            val cat = repo.createCategory("Tops","top")
            val sync = WardrobeSync(remote,database,owner)
            remote.loseResponse = true
            try { sync.run(); fail("Expected lost response") } catch (_: SocketTimeoutException) { }
            assertEquals(1,repo.pendingCount.first())
            assertTrue(sync.run())
            assertEquals(0,repo.pendingCount.first())
            assertEquals(1,remote.writes)
            assertEquals(1,database.wardrobeDao().findCategory(owner,cat.id)?.serverRevision)
        } finally { repo.close() }
    }
    @Test fun staleEditorCannotOverwriteUpdatedRecord() = runBlocking {
        val owner = id(); val database = db(); val repo = WardrobeRepository(database,owner)
        try {
            val cat = repo.createCategory("Tops","top")
            val old = repo.createItem(ClothingDraft(cat.id,"Original"))
            repo.updateItem(old.id,ClothingDraft(cat.id,"New"))
            try { repo.updateItem(old.id,ClothingDraft(cat.id,"Stale"), old); fail("Expected stale editor") }
            catch (e: WardrobeFailure) { assertEquals(WardrobeIssue.STALE_ITEM,e.issue) }
            assertEquals("New",repo.getItem(old.id).name)
        } finally { repo.close() }
    }
    @Test fun wireRejectsWrongOwnerAndCanonicalizesTombstone() {
        val owner = id()
        try { WardrobeWire.category(JSONObject().put("user_id",id()),owner); fail("Expected owner rejection") }
        catch (_: IllegalArgumentException) { }
        assertEquals("2026-01-01T00:00:00.123456Z", WardrobeWire.instant("2026-01-01T00:00:00.123456789Z"))
        assertTrue(WardrobeWire.same(JSONObject().put("deleted_at","2026-01-01T00:00:00Z"),
            JSONObject().put("deleted_at","2026-01-01T06:00:00+06:00")))
    }
    private class Objects : PhotoRemote {
        val objects = mutableMapOf<String,ByteArray>()
        var loseUploadResponse = false
        var failUpload = false
        var downloads = 0
        override suspend fun upload(owner: String,path: String,bytes: ByteArray) {
            PhotoPolicy.validateOwner(owner,path)
            if (failUpload) throw SocketTimeoutException("Test upload unavailable")
            if (objects.containsKey(path)) throw ApiFailure(409,"Duplicate")
            objects[path] = bytes.copyOf()
            if (loseUploadResponse) { loseUploadResponse = false; throw SocketTimeoutException("Test lost upload response") }
        }
        override suspend fun download(owner: String,path: String): ByteArray {
            PhotoPolicy.validateOwner(owner,path)
            downloads++
            return objects.getValue(path).copyOf()
        }
    }
    private fun image(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(64,48,Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(color)
            ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.JPEG,90,it)) }.toByteArray()
        } finally { bitmap.recycle() }
    }
    private fun clearTestPhotos(owner: String) { File(context.noBackupFilesDir,"wardrobe-photos/$owner").deleteRecursively() }
    @Test fun photoUploadFailureDoesNotPublishReference() = runBlocking {
        val owner = id(); val database = db(); val rows = Remote(owner); val objects = Objects(); val files = PhotoFiles(context)
        val repo = WardrobeRepository(database,owner,files)
        try {
            val category = repo.createCategory("Tops","top")
            val item = repo.createItem(ClothingDraft(category.id,"Photo item"),PhotoChange.Replace(image(Color.BLUE)))
            val path = requireNotNull(item.photoStoragePath)
            assertTrue(files.ready(owner,item.id,path))
            val sync = WardrobeSync(rows,database,owner,PhotoSync(files,objects))
            objects.failUpload = true
            try { sync.run(); fail("Expected upload failure") } catch (_: SocketTimeoutException) { }
            assertFalse(rows.tables["clothing_items"]?.containsKey(item.id) == true)
            assertEquals(1,repo.pendingCount.first())
            objects.failUpload = false
            assertTrue(sync.run())
            assertEquals(path,rows.tables.getValue("clothing_items").getValue(item.id).getString("photo_storage_path"))
            assertEquals(0,repo.pendingCount.first())
        } finally { repo.close(); clearTestPhotos(owner) }
    }
    @Test fun lostPhotoUploadResponseIsIdempotent() = runBlocking {
        val owner = id(); val database = db(); val rows = Remote(owner); val objects = Objects(); val files = PhotoFiles(context)
        val repo = WardrobeRepository(database,owner,files)
        try {
            val category = repo.createCategory("Tops","top")
            val item = repo.createItem(ClothingDraft(category.id,"Photo"),PhotoChange.Replace(image(Color.RED)))
            val sync = WardrobeSync(rows,database,owner,PhotoSync(files,objects))
            objects.loseUploadResponse = true
            try { sync.run(); fail("Expected lost response") } catch (_: SocketTimeoutException) { }
            assertEquals(1,objects.objects.size)
            assertTrue(sync.run())
            assertEquals(1,objects.objects.size)
            assertEquals(1,objects.downloads)
            assertEquals(0,repo.pendingCount.first())
            assertEquals(1,repo.getItem(item.id).serverRevision)
        } finally { repo.close(); clearTestPhotos(owner) }
    }
    @Test fun replacementRemovalAndPrivateCacheRecovery() = runBlocking {
        val owner = id(); val database = db(); val rows = Remote(owner); val objects = Objects(); val files = PhotoFiles(context)
        val repo = WardrobeRepository(database,owner,files)
        try {
            val category = repo.createCategory("Tops","top")
            val draft = ClothingDraft(category.id,"Photo")
            val first = repo.createItem(draft,PhotoChange.Replace(image(Color.BLUE)))
            val sync = WardrobeSync(rows,database,owner,PhotoSync(files,objects))
            assertTrue(sync.run())
            val replaced = repo.updateItem(first.id,draft,change=PhotoChange.Replace(image(Color.RED)))
            assertNotEquals(first.photoStoragePath,replaced.photoStoragePath)
            assertTrue(sync.run())
            val path = requireNotNull(replaced.photoStoragePath)
            assertArrayEquals(objects.objects.getValue(path),files.read(owner,first.id,path))
            clearTestPhotos(owner)
            assertFalse(files.ready(owner,first.id,path))
            assertTrue(sync.run())
            assertTrue(files.ready(owner,first.id,path))
            assertArrayEquals(objects.objects.getValue(path),files.read(owner,first.id,path))
            repo.updateItem(first.id,draft,change=PhotoChange.Remove)
            assertTrue(sync.run())
            assertNull(repo.getItem(first.id).photoStoragePath)
            assertTrue(rows.tables.getValue("clothing_items").getValue(first.id).isNull("photo_storage_path"))
            // Old objects are intentionally retained pending safe cleanup.
            assertEquals(2,objects.objects.size)
        } finally { repo.close(); clearTestPhotos(owner) }
    }

    @Test fun collectionSyncAndMembershipTombstones() = runBlocking {
        val owner=id(); val remote=Remote(owner); val database=db(); val second=db()
        val repo=WardrobeRepository(database,owner); val dao=database.wardrobeDao()
        try {
            val cat=repo.createCategory("Tops","top"); val item=repo.createItem(ClothingDraft(cat.id,"Shirt"))
            val c=repo.saveCollection(null,CollectionDraft("Summer","Summer",setOf(item.id)))
            val sync=WardrobeSync(remote,database,owner)
            assertTrue(sync.run()); assertEquals(0,repo.pendingCount.first())
            assertTrue(WardrobeSync(remote,second,owner).run())
            assertEquals(c.id,second.wardrobeDao().observeCollections(owner).first().single().id)
            assertEquals(item.id,second.wardrobeDao().activeMemberships(owner,c.id).single().clothingItemId)
            val old=dao.findCollection(owner,c.id)!!
            val originalLink=dao.activeMemberships(owner,c.id).single()
            repo.saveCollection(CollectionSnapshot(old,listOf(originalLink)),CollectionDraft("Summer",null,emptySet()))
            val newSnapshot=CollectionSnapshot(dao.findCollection(owner,c.id)!!,emptyList())
            repo.saveCollection(newSnapshot,CollectionDraft("Summer",null,setOf(item.id)))
            assertTrue(sync.run()); assertEquals(0,repo.pendingCount.first())
            assertFalse(remote.tables.getValue("collection_items").getValue(originalLink.id).isNull("deleted_at"))
            val latest=CollectionSnapshot(dao.findCollection(owner,c.id)!!,dao.activeMemberships(owner,c.id))
            repo.deleteCollection(latest); assertTrue(sync.run())
            assertFalse(remote.tables.getValue("seasonal_collections").getValue(c.id).isNull("deleted_at"))
            assertTrue(WardrobeSync(remote,second,owner).run())
            assertTrue(second.wardrobeDao().observeCollections(owner).first().isEmpty())
            assertEquals(item.id,second.wardrobeDao().observeItems(owner).first().single().id)
        } finally { repo.close(); second.close() }
    }
    @Test fun outfitCanvasSyncRoundTripAndMembershipTombstones()=runBlocking {
        val owner=id(); val remote=Remote(owner); val database=db(); val second=db()
        val repo=WardrobeRepository(database,owner); val dao=database.wardrobeDao()
        try {
            val cat=repo.createCategory("Tops","top")
            val a=repo.createItem(ClothingDraft(cat.id,"Shirt")); val b=repo.createItem(ClothingDraft(cat.id,"Coat")); val c=repo.createItem(ClothingDraft(cat.id,"Sweater"))
            val draft=OutfitDraft("Look",listOf(OutfitPlacement(a.id,0.12345678,0.4,1.234567,15.555,0),OutfitPlacement(b.id,0.6,0.7,0.9,-45.0,1)))
            val outfit=repo.saveOutfit(null,draft)
            val sync=WardrobeSync(remote,database,owner)
            assertTrue(sync.run()); assertEquals(0,repo.pendingCount.first())
            assertTrue(WardrobeSync(remote,second,owner).run())
            val secondDao=second.wardrobeDao()
            val pulled=OutfitSnapshot(secondDao.findOutfit(owner,outfit.id)!!,secondDao.activeOutfitItems(owner,outfit.id))
            assertEquals(OutfitRules.normalize(draft),OutfitRules.open(pulled,listOf(a,b,c)))
            val old=OutfitSnapshot(dao.findOutfit(owner,outfit.id)!!,dao.activeOutfitItems(owner,outfit.id))
            val removed=old.links.single { it.clothingItemId==a.id }
            val replacement=OutfitRules.add(OutfitDraft("Edit",listOf(OutfitPlacement(b.id,0.7,0.7,1.5,30.0,0))),c.id)
            repo.saveOutfit(old,replacement)
            assertTrue(sync.run()); assertEquals(0,repo.pendingCount.first())
            assertFalse(remote.tables.getValue("outfit_items").getValue(removed.id).isNull("deleted_at"))
            assertTrue(WardrobeSync(remote,second,owner).run())
            assertEquals(OutfitRules.normalize(replacement),OutfitRules.open(OutfitSnapshot(secondDao.findOutfit(owner,outfit.id)!!,secondDao.activeOutfitItems(owner,outfit.id)),listOf(a,b,c)))
            repo.deleteOutfit(OutfitSnapshot(dao.findOutfit(owner,outfit.id)!!,dao.activeOutfitItems(owner,outfit.id)))
            assertTrue(sync.run()); assertFalse(remote.tables.getValue("outfits").getValue(outfit.id).isNull("deleted_at"))
            assertTrue(WardrobeSync(remote,second,owner).run()); assertTrue(secondDao.observeOutfits(owner).first().isEmpty())
            assertEquals(3,secondDao.observeItems(owner).first().size)
        } finally { repo.close(); second.close() }
    }
    @Test fun outfitLostResponseAndRevisionConflictPreserveLocalDraft()=runBlocking {
        val owner=id(); val remote=Remote(owner); val database=db(); val repo=WardrobeRepository(database,owner); val dao=database.wardrobeDao()
        try {
            val cat=repo.createCategory("Tops","top"); val item=repo.createItem(ClothingDraft(cat.id,"Shirt"))
            val sync=WardrobeSync(remote,database,owner); assertTrue(sync.run())
            val draft=OutfitRules.add(OutfitDraft("Look"),item.id); val outfit=repo.saveOutfit(null,draft)
            remote.afterWrite={ table,_ -> if(table=="outfit_items") remote.loseResponse=true }
            try { sync.run(); fail("Expected response loss") } catch (_:SocketTimeoutException) { }
            remote.afterWrite=null
            assertTrue(sync.run()); assertEquals(1,remote.tables.getValue("outfit_items").size); assertEquals(0,repo.pendingCount.first())
            val old=OutfitSnapshot(dao.findOutfit(owner,outfit.id)!!,dao.activeOutfitItems(owner,outfit.id))
            val link=old.links.single()
            val changed=draft.copy(placements=draft.placements.map { it.copy(x=0.8) })
            repo.saveOutfit(old,changed)
            remote.tables.getValue("outfit_items").getValue(link.id).put("canvas_x",0.1).put("revision",2)
            assertFalse(sync.run())
            assertEquals(0.8,requireNotNull(dao.findOutfitItem(owner,link.id)?.canvasX),0.0)
            assertEquals(0.1,remote.tables.getValue("outfit_items").getValue(link.id).getDouble("canvas_x"),0.0)
            assertNotNull(dao.pendingRecord(owner,"outfit_item",link.id))
        } finally { repo.close() }
    }
    @Test fun outfitFeedbackRoundTripClearAndConflict()=runBlocking {
        val owner=id(); val remote=Remote(owner); val database=db(); val second=db()
        val repo=WardrobeRepository(database,owner); val dao=database.wardrobeDao()
        try {
            val cat=repo.createCategory("Tops","top"); val item=repo.createItem(ClothingDraft(cat.id,"Shirt"))
            val outfit=repo.saveOutfit(null,OutfitRules.add(OutfitDraft("Look"),item.id))
            val sync=WardrobeSync(remote,database,owner)
            assertTrue(sync.run())
            val old=dao.findOutfit(owner,outfit.id)!!
            repo.saveOutfitFeedback(old,OutfitFeedback(4,"Great for work"))
            assertTrue(sync.run()); assertEquals(0,repo.pendingCount.first())
            val row=remote.tables.getValue("outfits").getValue(outfit.id)
            assertEquals(4,row.getInt("rating")); assertEquals("Great for work",row.getString("notes"))
            assertTrue(WardrobeSync(remote,second,owner).run())
            val pulled=second.wardrobeDao().findOutfit(owner,outfit.id)!!
            assertEquals(4,pulled.rating); assertEquals("Great for work",pulled.notes)
            repo.saveOutfitFeedback(dao.findOutfit(owner,outfit.id)!!,OutfitFeedback())
            assertTrue(sync.run()); assertTrue(remote.tables.getValue("outfits").getValue(outfit.id).isNull("rating"))
            assertTrue(remote.tables.getValue("outfits").getValue(outfit.id).isNull("notes"))
            assertTrue(WardrobeSync(remote,second,owner).run())
            assertNull(second.wardrobeDao().findOutfit(owner,outfit.id)?.rating)
            assertNull(second.wardrobeDao().findOutfit(owner,outfit.id)?.notes)
            val current=dao.findOutfit(owner,outfit.id)!!
            repo.saveOutfitFeedback(current,OutfitFeedback(5,"Local"))
            remote.tables.getValue("outfits").getValue(outfit.id).put("rating",2).put("revision",current.serverRevision!!+1)
            assertFalse(sync.run())
            assertEquals(5,dao.findOutfit(owner,outfit.id)?.rating)
            assertNotNull(dao.pendingRecord(owner,"outfit",outfit.id))
            assertEquals(1,dao.activeOutfitItems(owner,outfit.id).size)
        } finally { repo.close(); second.close() }
    }
    @Test fun calendarRoundTripReminderClearTombstoneAndConflict()=runBlocking {
        val owner=id(); val remote=Remote(owner); val database=db(); val second=db()
        val repo=WardrobeRepository(database,owner); val dao=database.wardrobeDao()
        try {
            val c=repo.createCategory("Top","top"); val item=repo.createItem(ClothingDraft(c.id,"Shirt"))
            val outfit=repo.saveOutfit(null,OutfitRules.add(OutfitDraft("Look"),item.id))
            val day=java.time.LocalDate.now().plusDays(3)
            val at=java.time.Instant.now().plusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
            val plan=repo.savePlan(null,PlanDraft(outfit.id,day,"Work",at))
            val sync=WardrobeSync(remote,database,owner)
            assertTrue(sync.run()); assertEquals(0,repo.pendingCount.first())
            val row=remote.tables.getValue("calendar_plans").getValue(plan.id)
            assertEquals(day.toString(),row.getString("wear_date")); assertTrue(row.getBoolean("reminder_enabled")); assertEquals(at.toString(),row.getString("reminder_at"))
            assertTrue(WardrobeSync(remote,second,owner).run()); assertEquals(at.toString(),second.wardrobeDao().findPlan(owner,plan.id)?.reminderAt)
            val old=dao.findPlan(owner,plan.id)!!
            repo.savePlan(old,PlanDraft(outfit.id,day,"Edited")); assertTrue(sync.run())
            val clear=remote.tables.getValue("calendar_plans").getValue(plan.id)
            assertFalse(clear.getBoolean("reminder_enabled")); assertTrue(clear.isNull("reminder_at"))
            val current=dao.findPlan(owner,plan.id)!!
            repo.savePlan(current,PlanDraft(outfit.id,day,"Local"))
            clear.put("revision",current.serverRevision!!+1).put("note","Remote")
            assertFalse(sync.run()); assertEquals("Local",dao.findPlan(owner,plan.id)?.note); assertNotNull(dao.pendingRecord(owner,"plan",plan.id))
            // Simulate restoring the matching server revision to verify tombstone upload separately.
            clear.put("revision",current.serverRevision).put("note",current.note)
            repo.deletePlan(dao.findPlan(owner,plan.id)!!); assertTrue(sync.run())
            assertFalse(remote.tables.getValue("calendar_plans").getValue(plan.id).isNull("deleted_at"))
            assertTrue(WardrobeSync(remote,second,owner).run()); assertTrue(second.wardrobeDao().observePlans(owner).first().isEmpty())
            assertEquals(1,repo.outfits.first().size)
        } finally { repo.close(); second.close() }
    }
    @Test fun packingRoundTripReaddAndTombstones() = runBlocking {
        val owner=id(); val remote=Remote(owner); val database=db(); val second=db(); val repo=WardrobeRepository(database,owner)
        try {
            val cat=repo.createCategory("Tops","top"); val item=repo.createItem(ClothingDraft(cat.id,"Shirt"))
            val trip=repo.savePackingList(null,PackingDraft("Trip","2026-12-20","2026-12-24","Notes"))
            repo.addPackingItems(trip.id,setOf(item.id)); val original=repo.packingItems.first().single()
            val sync=WardrobeSync(remote,database,owner); assertTrue(sync.run())
            val current=database.wardrobeDao().findPackingItem(owner,original.id)!!; repo.setPacked(current,true)
            assertTrue(sync.run()); assertTrue(WardrobeSync(remote,second,owner).run())
            val remoteEntry=second.wardrobeDao().findPackingItem(owner,original.id)!!
            assertTrue(remoteEntry.isPacked); assertNotNull(remoteEntry.packedAt)
            assertEquals("Notes",second.wardrobeDao().findPackingList(owner,trip.id)!!.notes)
            repo.removePackingItem(database.wardrobeDao().findPackingItem(owner,original.id)!!)
            repo.addPackingItems(trip.id,setOf(item.id)); assertTrue(sync.run())
            assertFalse(remote.tables.getValue("packing_items").getValue(original.id).isNull("deleted_at"))
            val replacement=repo.packingItems.first().single(); assertFalse(replacement.isPacked)
            repo.deletePackingList(database.wardrobeDao().findPackingList(owner,trip.id)!!); assertTrue(sync.run())
            assertFalse(remote.tables.getValue("packing_lists").getValue(trip.id).isNull("deleted_at"))
            assertTrue(WardrobeSync(remote,second,owner).run()); assertTrue(second.wardrobeDao().observePackingItems(owner).first().isEmpty())
            assertNotNull(second.wardrobeDao().findItem(owner,item.id)); assertEquals(0,repo.pendingCount.first())
        } finally { repo.close(); second.close() }
    }
    @Test fun packingLostResponseAndRevisionConflictPreservePendingChange() = runBlocking {
        val owner=id(); val remote=Remote(owner); val database=db(); val repo=WardrobeRepository(database,owner)
        try {
            val cat=repo.createCategory("Tops","top"); val item=repo.createItem(ClothingDraft(cat.id,"Shirt"))
            val trip=repo.savePackingList(null,PackingDraft("Trip")); repo.addPackingItems(trip.id,setOf(item.id))
            val sync=WardrobeSync(remote,database,owner)
            remote.afterWrite={ table,_ -> if(table=="packing_items") remote.loseResponse=true }
            try { sync.run(); fail("Expected lost response") } catch (_: SocketTimeoutException) { }
            remote.afterWrite=null; assertTrue(sync.run()); assertEquals(1,remote.tables.getValue("packing_items").size)
            val entry=repo.packingItems.first().single(); repo.setPacked(entry,true)
            remote.tables.getValue("packing_items").getValue(entry.id).put("revision",entry.serverRevision!!+1)
            assertFalse(sync.run()); assertTrue(repo.packingItems.first().single().isPacked)
            assertFalse(remote.tables.getValue("packing_items").getValue(entry.id).getBoolean("is_packed"))
            assertNotNull(database.wardrobeDao().pendingRecord(owner,"packing_item",entry.id))
        } finally { repo.close() }
    }
    @Test fun remoteGarmentTombstoneArchivesPackingReference() = runBlocking {
        val owner=id(); val remote=Remote(owner); val database=db(); val repo=WardrobeRepository(database,owner)
        try {
            val cat=repo.createCategory("Tops","top"); val item=repo.createItem(ClothingDraft(cat.id,"Shirt"))
            val trip=repo.savePackingList(null,PackingDraft("Trip")); repo.addPackingItems(trip.id,setOf(item.id))
            val sync=WardrobeSync(remote,database,owner); assertTrue(sync.run()); val entry=repo.packingItems.first().single()
            remote.tables.getValue("clothing_items").getValue(item.id).put("deleted_at","2026-12-08T00:00:00+00:00").put("revision",2)
            assertTrue(sync.run()); assertTrue(repo.packingItems.first().isEmpty())
            assertFalse(remote.tables.getValue("packing_items").getValue(entry.id).isNull("deleted_at")); assertEquals(0,repo.pendingCount.first())
        } finally { repo.close() }
    }
    @Test fun concurrentPackingDuplicatesRemainPendingAndCanBeResolved() = runBlocking {
        val owner=id(); val remote=Remote(owner); val first=db(); val second=db(); val a=WardrobeRepository(first,owner); val b=WardrobeRepository(second,owner)
        try {
            val cat=a.createCategory("Tops","top"); val item=a.createItem(ClothingDraft(cat.id,"Shirt"))
            val trip=a.savePackingList(null,PackingDraft("Trip")); val syncA=WardrobeSync(remote,first,owner); val syncB=WardrobeSync(remote,second,owner)
            assertTrue(syncA.run()); assertTrue(syncB.run())
            a.addPackingItems(trip.id,setOf(item.id)); b.addPackingItems(trip.id,setOf(item.id))
            val pending=b.packingItems.first().single(); assertTrue(syncA.run()); assertFalse(syncB.run())
            assertEquals(2,b.packingItems.first().size); assertNotNull(second.wardrobeDao().pendingRecord(owner,"packing_item",pending.id))
            assertEquals(0 to 1,PackingRules.progress(b.packingItems.first()))
            b.removePackingItem(second.wardrobeDao().findPackingItem(owner,pending.id)!!); assertTrue(syncB.run())
            assertEquals(1,b.packingItems.first().size); assertEquals(0,b.pendingCount.first())
            assertEquals(1,remote.tables.getValue("packing_items").values.count { it.isNull("deleted_at") })
        } finally { a.close(); b.close() }
    }
}
