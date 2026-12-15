package com.kaporvia.android.data

import android.content.Context
import androidx.room.withTransaction
import com.kaporvia.android.data.local.*
import com.kaporvia.android.data.photo.*
import java.time.Instant
import java.util.UUID

/** Local-only repository. Production caller must bind it to the authorized account and close on sign-out. */
internal class WardrobeRepository internal constructor(
    private val database: WardrobeDatabase,
    ownerId: String,
    private val photos: PhotoFiles? = null
) : AutoCloseable {
    private val owner = WardrobeRules.id(ownerId)
    private val dao = database.wardrobeDao()
    val categories = dao.observeCategories(owner)
    val items = dao.observeItems(owner)
    val collections = dao.observeCollections(owner)
    val memberships = dao.observeMemberships(owner)
    val outfits = dao.observeOutfits(owner)
    val outfitItems = dao.observeOutfitItems(owner)
    val plans = dao.observePlans(owner)
    val packingLists = dao.observePackingLists(owner)
    val packingItems = dao.observePackingItems(owner)
    val pendingCount = dao.observePendingCount(owner)

    private fun newId() = UUID.randomUUID().toString()
    private suspend fun mark(kind: String, id: String) {
        dao.putPending(PendingMutation(owner, kind, id, newId(), System.currentTimeMillis()))
    }
    private suspend fun category(id: String): ClothingCategoryEntity =
        dao.findCategory(owner, WardrobeRules.id(id))?.takeIf { it.deletedAt == null }
            ?: throw WardrobeFailure(WardrobeIssue.CATEGORY_MISSING)
    private suspend fun item(id: String): ClothingItemEntity =
        dao.findItem(owner, WardrobeRules.id(id))?.takeIf { it.deletedAt == null }
            ?: throw WardrobeFailure(WardrobeIssue.ITEM_MISSING)
    private suspend fun uniqueCategory(name: String, except: String? = null) {
        if (dao.activeCategories(owner).any { it.id != except && it.name.equals(name, ignoreCase = true) })
            throw WardrobeFailure(WardrobeIssue.DUPLICATE_CATEGORY)
    }
    suspend fun getItem(id: String) = item(id)
    suspend fun createCategory(name: String, slot: String): ClothingCategoryEntity = database.withTransaction {
        val clean = WardrobeRules.name(name, 60)
        uniqueCategory(clean)
        val category = ClothingCategoryEntity(owner, newId(), clean, WardrobeRules.slot(slot))
        dao.insertCategory(category)
        mark("category", category.id)
        category
    }
    private fun checkExpectedCategory(old: ClothingCategoryEntity, expected: ClothingCategoryEntity?) {
        if (expected != null && old.copy(serverRevision = expected.serverRevision,
                serverCreatedAt = expected.serverCreatedAt, serverUpdatedAt = expected.serverUpdatedAt) != expected)
            throw WardrobeFailure(WardrobeIssue.STALE_CATEGORY)
    }
    suspend fun updateCategory(id: String, name: String, slot: String, expected: ClothingCategoryEntity? = null): ClothingCategoryEntity = database.withTransaction {
        val old = category(id)
        checkExpectedCategory(old, expected)
        val clean = WardrobeRules.name(name, 60)
        uniqueCategory(clean, old.id)
        val next = old.copy(name = clean, slotKind = WardrobeRules.slot(slot))
        if (next != old) {
            check(dao.updateCategory(next) == 1)
            mark("category", next.id)
        }
        next
    }
    suspend fun deleteCategory(id: String, expected: ClothingCategoryEntity? = null): Unit = database.withTransaction {
        val old = category(id)
        checkExpectedCategory(old, expected)
        if (dao.activeItemCount(owner, old.id) != 0) throw WardrobeFailure(WardrobeIssue.CATEGORY_IN_USE)
        check(dao.updateCategory(old.copy(deletedAt = Instant.now().toString())) == 1)
        mark("category", old.id)
    }
    private fun photo(id: String, old: String?, change: PhotoChange): String? = when(change) {
        PhotoChange.Keep -> old
        PhotoChange.Remove -> null
        is PhotoChange.Replace -> requireNotNull(photos).storeNew(owner,id,change.bytes)
    }
    suspend fun createItem(draft: ClothingDraft, change: PhotoChange = PhotoChange.Keep): ClothingItemEntity = database.withTransaction {
        val d = WardrobeRules.clothing(draft)
        category(d.categoryId)
        val id = newId()
        val next = ClothingItemEntity(owner, id, d.categoryId, d.name,
            d.primaryColor, d.colorHex, d.occasion, d.brand, d.notes, photoStoragePath = photo(id,null,change))
        dao.insertItem(next)
        mark("item", next.id)
        next
    }
    // A background pull must not silently overwrite changes from a stale editor.
    private fun checkExpected(old: ClothingItemEntity, expected: ClothingItemEntity?) {
        if (expected != null && old.copy(serverRevision = expected.serverRevision,
                serverCreatedAt = expected.serverCreatedAt, serverUpdatedAt = expected.serverUpdatedAt) != expected)
            throw WardrobeFailure(WardrobeIssue.STALE_ITEM)
    }
    suspend fun updateItem(id: String, draft: ClothingDraft, expected: ClothingItemEntity? = null, change: PhotoChange = PhotoChange.Keep): ClothingItemEntity = database.withTransaction {
        val old = item(id)
        checkExpected(old, expected)
        val d = WardrobeRules.clothing(draft)
        category(d.categoryId)
        val next = old.copy(categoryId = d.categoryId, name = d.name, primaryColor = d.primaryColor,
            colorHex = d.colorHex, occasion = d.occasion, brand = d.brand, notes = d.notes,
            photoStoragePath = photo(old.id,old.photoStoragePath,change))
        if (next != old) {
            check(dao.updateItem(next) == 1)
            mark("item", next.id)
        }
        next
    }
    suspend fun deleteItem(id: String, expected: ClothingItemEntity? = null): Unit = database.withTransaction {
        val old = item(id)
        checkExpected(old, expected)
        check(dao.updateItem(old.copy(deletedAt = Instant.now().toString(), photoStoragePath = null)) == 1)
        mark("item", old.id)
        // Keep the garment tombstone and archive its active collection links atomically.
        for (link in dao.membershipsOfItem(owner, old.id)) archiveLink(link)
        for (link in dao.outfitsOfItem(owner,old.id)) archiveOutfitLink(link)
        for (entry in dao.packingItemsOfClothing(owner, old.id)) archivePackingItem(entry)
    }
    private suspend fun archiveLink(link: CollectionItemEntity) {
        dao.upsertMembership(link.copy(deletedAt = Instant.now().toString()))
        mark("collection_item", link.id)
    }
    private suspend fun checkCollection(expected: CollectionSnapshot): CollectionEntity {
        val old = dao.findCollection(owner, WardrobeRules.id(expected.collection.id))?.takeIf { it.deletedAt == null }
            ?: throw WardrobeFailure(WardrobeIssue.COLLECTION_MISSING)
        if (!CollectionRules.sameContent(old, expected.collection) ||
            !CollectionRules.sameLinks(dao.activeMemberships(owner, old.id), expected.links))
            throw WardrobeFailure(WardrobeIssue.STALE_COLLECTION)
        return old
    }
    suspend fun saveCollection(expected: CollectionSnapshot?, draft: CollectionDraft): CollectionEntity = database.withTransaction {
        val d = CollectionRules.normalize(draft)
        val old = expected?.let { checkCollection(it) }
        if (dao.activeCollections(owner).any { it.id != old?.id && it.title.equals(d.title, ignoreCase = true) })
            throw WardrobeFailure(WardrobeIssue.DUPLICATE_COLLECTION)
        for (id in d.itemIds) item(id)
        val next = old?.copy(title = d.title, seasonLabel = d.season) ?: CollectionEntity(owner, newId(), d.title, d.season)
        if (next != old) { dao.upsertCollection(next); mark("collection", next.id) }
        val existing = dao.activeMemberships(owner, next.id)
        for (link in existing) if (link.clothingItemId !in d.itemIds) archiveLink(link)
        val added = d.itemIds - existing.map { it.clothingItemId }.toSet()
        for (id in added) {
            val link = CollectionItemEntity(owner, newId(), next.id, id)
            dao.upsertMembership(link)
            mark("collection_item", link.id)
        }
        next
    }
    suspend fun deleteCollection(expected: CollectionSnapshot): Unit = database.withTransaction {
        val old = checkCollection(expected)
        for (link in dao.activeMemberships(owner, old.id)) archiveLink(link)
        dao.upsertCollection(old.copy(deletedAt = Instant.now().toString()))
        mark("collection", old.id)
    }
    private suspend fun archiveOutfitLink(link: OutfitItemEntity) {
        dao.upsertOutfitItem(link.copy(deletedAt=Instant.now().toString()))
        mark("outfit_item",link.id)
    }
    private suspend fun checkOutfit(expected: OutfitSnapshot, compositionOnly: Boolean = false): OutfitEntity {
        val old=dao.findOutfit(owner,WardrobeRules.id(expected.outfit.id))?.takeIf { it.deletedAt==null }
            ?: throw WardrobeFailure(WardrobeIssue.OUTFIT_MISSING)
        if (!(if (compositionOnly) OutfitFeedbackRules.sameComposition(old,expected.outfit) else OutfitRules.sameContent(old,expected.outfit)) ||
            !OutfitRules.sameLinks(dao.activeOutfitItems(owner,old.id),expected.links))
            throw WardrobeFailure(WardrobeIssue.STALE_OUTFIT)
        return old
    }
    suspend fun saveOutfit(expected: OutfitSnapshot?,draft: OutfitDraft): OutfitEntity = database.withTransaction {
        val d=OutfitRules.normalize(draft)
        val old=expected?.let { checkOutfit(it,compositionOnly=true) }
        // Resolve owner-scoped active garments/categories inside the same write transaction.
        val slots=d.placements.associate { p -> p.itemId to category(item(p.itemId).categoryId).slotKind }
        val next=old?.copy(title=d.title) ?: OutfitEntity(owner,newId(),d.title)
        if (next!=old) { dao.upsertOutfit(next); mark("outfit",next.id) }
        val existing=dao.activeOutfitItems(owner,next.id)
        val ids=d.placements.map { it.itemId }.toSet()
        for (link in existing) if (link.clothingItemId !in ids) archiveOutfitLink(link)
        val retained=existing.filter { it.clothingItemId in ids }
        val byItem=retained.associateBy { it.clothingItemId }
        val used=retained.groupBy { it.slot }.mapValues { (_,links) -> links.map { it.slotPosition }.toMutableSet() }.toMutableMap()
        for (p in d.placements) {
            val previous=byItem[p.itemId]
            // Do not repurpose an existing slot position when rearranging layers. This avoids
            // transient unique-index collisions when server updates arrive separately.
            val link=previous ?: run {
                val slot=slots.getValue(p.itemId)
                val positions=used.getOrPut(slot) { mutableSetOf() }
                val position=(0..32767).firstOrNull { it !in positions } ?: throw WardrobeFailure(WardrobeIssue.INVALID_OUTFIT)
                positions.add(position)
                OutfitItemEntity(owner,newId(),next.id,p.itemId,slot,position)
            }
            val updated=link.copy(canvasX=p.x,canvasY=p.y,canvasScale=p.scale,canvasRotation=p.rotation,canvasLayer=p.layer)
            if (updated!=previous) { dao.upsertOutfitItem(updated); mark("outfit_item",updated.id) }
        }
        next
    }
    suspend fun saveOutfitFeedback(expected: OutfitEntity, feedback: OutfitFeedback): OutfitEntity = database.withTransaction {
        val clean=OutfitFeedbackRules.normalize(feedback)
        if(expected.userId!=owner) throw WardrobeFailure(WardrobeIssue.OUTFIT_MISSING)
        val old=dao.findOutfit(owner,WardrobeRules.id(expected.id))?.takeIf { it.deletedAt==null }
            ?: throw WardrobeFailure(WardrobeIssue.OUTFIT_MISSING)
        if(!OutfitFeedbackRules.same(old,expected)) throw WardrobeFailure(WardrobeIssue.STALE_OUTFIT)
        val next=old.copy(rating=clean.rating,notes=clean.notes)
        if(next!=old) { dao.upsertOutfit(next); mark("outfit",next.id) }
        next
    }
    suspend fun deleteOutfit(expected: OutfitSnapshot): Unit = database.withTransaction {
        val old=checkOutfit(expected)
        for (link in dao.activeOutfitItems(owner,old.id)) archiveOutfitLink(link)
        for (plan in dao.plansOfOutfit(owner,old.id)) archivePlan(plan)
        dao.upsertOutfit(old.copy(deletedAt=Instant.now().toString()))
        mark("outfit",old.id)
    }
    private suspend fun checkedPlan(expected:CalendarPlanEntity):CalendarPlanEntity {
        if(expected.userId!=owner) throw WardrobeFailure(WardrobeIssue.PLAN_MISSING)
        val old=dao.findPlan(owner,WardrobeRules.id(expected.id))?.takeIf { it.deletedAt==null }
            ?: throw WardrobeFailure(WardrobeIssue.PLAN_MISSING)
        if(!PlannerRules.same(old,expected)) throw WardrobeFailure(WardrobeIssue.STALE_PLAN)
        return old
    }
    suspend fun savePlan(expected:CalendarPlanEntity?,draft:PlanDraft):CalendarPlanEntity=database.withTransaction {
        val old=expected?.let { checkedPlan(it) }
        val d=PlannerRules.normalize(draft,Instant.now(),java.time.ZoneId.systemDefault(),old)
        val outfit=dao.findOutfit(owner,d.outfitId)?.takeIf { it.deletedAt==null }
            ?: throw WardrobeFailure(WardrobeIssue.OUTFIT_MISSING)
        if(dao.activeOutfitItems(owner,outfit.id).none { link -> dao.findItem(owner,link.clothingItemId)?.let { it.deletedAt==null }==true })
            throw WardrobeFailure(WardrobeIssue.INVALID_OUTFIT)
        val date=d.date.toString()
        if(dao.planForDay(owner,date)?.let { it.id!=old?.id }==true) throw WardrobeFailure(WardrobeIssue.PLAN_DATE_USED)
        val next=(old ?: CalendarPlanEntity(owner,newId(),d.outfitId,date)).copy(outfitId=d.outfitId,wearDate=date,note=d.note,reminderEnabled=d.reminder!=null,reminderAt=d.reminder?.toString())
        if(next!=old) { dao.upsertPlan(next); mark("plan",next.id) }
        next
    }
    private suspend fun archivePlan(plan:CalendarPlanEntity) {
        dao.upsertPlan(plan.copy(deletedAt=Instant.now().toString(),reminderEnabled=false,reminderAt=null))
        mark("plan",plan.id)
    }
    suspend fun deletePlan(expected:CalendarPlanEntity):Unit=database.withTransaction { archivePlan(checkedPlan(expected)) }
    private suspend fun activeTrip(id: String): PackingListEntity =
        dao.findPackingList(owner, WardrobeRules.id(id))?.takeIf { it.deletedAt == null }
            ?: throw WardrobeFailure(WardrobeIssue.PACKING_MISSING)
    private suspend fun checkedTrip(expected: PackingListEntity): PackingListEntity {
        if (expected.userId != owner) throw WardrobeFailure(WardrobeIssue.PACKING_MISSING)
        val current = activeTrip(expected.id)
        if (!PackingRules.same(current, expected)) throw WardrobeFailure(WardrobeIssue.PACKING_STALE)
        return current
    }
    suspend fun savePackingList(expected: PackingListEntity?, draft: PackingDraft): PackingListEntity = database.withTransaction {
        val old = expected?.let { checkedTrip(it) }
        val d = PackingRules.normalize(draft)
        val next = (old ?: PackingListEntity(owner, newId(), d.title)).copy(title = d.title,
            startDate = d.startDate, endDate = d.endDate, notes = d.notes)
        if (next != old) { dao.upsertPackingList(next); mark("packing_list", next.id) }
        next
    }
    suspend fun addPackingItems(tripId: String, itemIds: Set<String>): Unit = database.withTransaction {
        val trip = activeTrip(tripId)
        // Validate all requested garments before any write. Repeated selection is idempotent.
        for (id in itemIds) item(id)
        val existing = dao.activePackingItems(owner, trip.id).map { it.clothingItemId }.toSet()
        for (id in itemIds - existing) {
            val entry = PackingItemEntity(owner, newId(), trip.id, id)
            dao.upsertPackingItem(entry); mark("packing_item", entry.id)
        }
    }
    private suspend fun checkedPackingItem(expected: PackingItemEntity): PackingItemEntity {
        if (expected.userId != owner) throw WardrobeFailure(WardrobeIssue.PACKING_MISSING)
        val current = dao.findPackingItem(owner, WardrobeRules.id(expected.id))?.takeIf { it.deletedAt == null }
            ?: throw WardrobeFailure(WardrobeIssue.PACKING_MISSING)
        activeTrip(current.packingListId); item(current.clothingItemId)
        if (!PackingRules.same(current, expected)) throw WardrobeFailure(WardrobeIssue.PACKING_STALE)
        return current
    }
    suspend fun setPacked(expected: PackingItemEntity, packed: Boolean): Unit = database.withTransaction {
        val old = checkedPackingItem(expected)
        if (old.isPacked != packed) {
            val next = old.copy(isPacked = packed, packedAt = if (packed) Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS).toString() else null)
            dao.upsertPackingItem(next); mark("packing_item", next.id)
        }
    }
    private suspend fun archivePackingItem(entry: PackingItemEntity) {
        dao.upsertPackingItem(entry.copy(deletedAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS).toString()))
        mark("packing_item", entry.id)
    }
    suspend fun removePackingItem(expected: PackingItemEntity): Unit = database.withTransaction { archivePackingItem(checkedPackingItem(expected)) }
    suspend fun deletePackingList(expected: PackingListEntity): Unit = database.withTransaction {
        val old = checkedTrip(expected)
        for (entry in dao.activePackingItems(owner, old.id)) archivePackingItem(entry)
        dao.upsertPackingList(old.copy(deletedAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS).toString()))
        mark("packing_list", old.id)
    }
    override fun close() = database.close()

    companion object {
        fun open(context: Context, authorizedOwner: String): WardrobeRepository =
            WardrobeRepository(WardrobeDatabase.open(context, WardrobeRules.id(authorizedOwner)), authorizedOwner, PhotoFiles(context))
    }
}
