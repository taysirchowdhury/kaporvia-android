package com.kaporvia.android.data.sync

import androidx.room.withTransaction
import com.kaporvia.android.data.photo.PhotoPolicy
import com.kaporvia.android.data.photo.PhotoSync
import com.kaporvia.android.auth.AuthRepository
import com.kaporvia.android.auth.ApiFailure
import com.kaporvia.android.data.WardrobeRules
import com.kaporvia.android.data.local.*
import org.json.JSONObject
import org.json.JSONArray
import java.time.temporal.ChronoUnit
import java.time.OffsetDateTime
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

internal class SyncConflict : IllegalStateException("Wardrobe conflict")

/** Wire format is deliberately independent of local database columns. */
internal object WardrobeWire {
    private fun JSONObject.field(key: String): String? = if (isNull(key)) null else getString(key)
    private fun JSONObject.nullable(key: String, value: String?) = put(key, value ?: JSONObject.NULL)
    internal fun instant(value: String?): String? = value?.let { OffsetDateTime.parse(it).toInstant().truncatedTo(ChronoUnit.MICROS).toString() }
    fun category(row: JSONObject, owner: String): ClothingCategoryEntity {
        require(row.getString("user_id") == owner)
        return ClothingCategoryEntity(owner, WardrobeRules.id(row.getString("id")), row.getString("name"),
            WardrobeRules.slot(row.getString("slot_kind")), row.getInt("revision").also { require(it > 0) },
            row.getString("created_at"), row.getString("updated_at"), instant(row.field("deleted_at")))
    }
    fun item(row: JSONObject, owner: String): ClothingItemEntity {
        require(row.getString("user_id") == owner)
        return ClothingItemEntity(owner, WardrobeRules.id(row.getString("id")), WardrobeRules.id(row.getString("category_id")),
            row.getString("name"), row.field("primary_color"), row.field("color_hex"), row.field("occasion"),
            row.field("brand"), row.field("notes"), row.field("photo_storage_path")?.let { PhotoPolicy.validate(owner,row.getString("id"),it) },
            row.getInt("revision").also { require(it > 0) }, row.getString("created_at"), row.getString("updated_at"),
            instant(row.field("deleted_at")))
    }
    fun body(c: ClothingCategoryEntity) = JSONObject().put("name", c.name).put("slot_kind", c.slotKind)
        .nullable("deleted_at", instant(c.deletedAt))
    fun body(i: ClothingItemEntity) = JSONObject().put("category_id", i.categoryId).put("name", i.name)
        .nullable("primary_color", i.primaryColor).nullable("color_hex", i.colorHex).nullable("occasion", i.occasion)
        .nullable("brand", i.brand).nullable("notes", i.notes).nullable("photo_storage_path", i.photoStoragePath)
        .nullable("deleted_at", instant(i.deletedAt))
    fun collection(row: JSONObject, owner: String): CollectionEntity {
        require(row.getString("user_id") == owner)
        return CollectionEntity(owner, WardrobeRules.id(row.getString("id")), row.getString("title"), row.field("season_label"),
            row.getInt("revision").also { require(it > 0) }, row.getString("created_at"), row.getString("updated_at"), instant(row.field("deleted_at")))
    }
    fun membership(row: JSONObject, owner: String): CollectionItemEntity {
        require(row.getString("user_id") == owner)
        return CollectionItemEntity(owner, WardrobeRules.id(row.getString("id")), WardrobeRules.id(row.getString("collection_id")),
            WardrobeRules.id(row.getString("clothing_item_id")), row.getInt("revision").also { require(it > 0) },
            row.getString("created_at"), row.getString("updated_at"), instant(row.field("deleted_at")))
    }
    fun body(c: CollectionEntity) = JSONObject().put("title", c.title).nullable("season_label", c.seasonLabel).nullable("deleted_at", instant(c.deletedAt))
    fun body(m: CollectionItemEntity) = JSONObject().put("collection_id", m.collectionId).put("clothing_item_id", m.clothingItemId).nullable("deleted_at", instant(m.deletedAt))
    fun plan(row:JSONObject,owner:String):CalendarPlanEntity {
        require(row.getString("user_id")==owner)
        val date=java.time.LocalDate.parse(row.getString("wear_date")).toString()
        val enabled=row.getBoolean("reminder_enabled")
        val at=instant(row.field("reminder_at"))
        require(!enabled || at!=null)
        return CalendarPlanEntity(owner,WardrobeRules.id(row.getString("id")),WardrobeRules.id(row.getString("outfit_id")),date,row.field("note"),enabled,at,
            row.getInt("revision").also { require(it>0) },row.getString("created_at"),row.getString("updated_at"),instant(row.field("deleted_at")))
    }
    fun body(p:CalendarPlanEntity)=JSONObject().put("outfit_id",p.outfitId).put("wear_date",p.wearDate).nullable("note",p.note)
        .put("reminder_enabled",p.reminderEnabled).nullable("reminder_at",instant(p.reminderAt)).nullable("deleted_at",instant(p.deletedAt))
    fun packingList(row: JSONObject, owner: String): PackingListEntity {
        require(row.getString("user_id") == owner)
        val start = row.field("start_date")?.let { java.time.LocalDate.parse(it).toString() }
        val end = row.field("end_date")?.let { java.time.LocalDate.parse(it).toString() }
        require(start == null || end == null || end >= start)
        return PackingListEntity(owner, WardrobeRules.id(row.getString("id")), row.getString("title"), start, end, row.field("notes"),
            row.getInt("revision").also { require(it > 0) }, row.getString("created_at"), row.getString("updated_at"), instant(row.field("deleted_at")))
    }
    fun packingItem(row: JSONObject, owner: String): PackingItemEntity {
        require(row.getString("user_id") == owner)
        val packed = row.getBoolean("is_packed")
        val at = instant(row.field("packed_at"))
        require(packed == (at != null))
        return PackingItemEntity(owner, WardrobeRules.id(row.getString("id")), WardrobeRules.id(row.getString("packing_list_id")),
            WardrobeRules.id(row.getString("clothing_item_id")), packed, at, row.getInt("revision").also { require(it > 0) },
            row.getString("created_at"), row.getString("updated_at"), instant(row.field("deleted_at")))
    }
    fun body(p: PackingListEntity) = JSONObject().put("title", p.title).nullable("start_date", p.startDate)
        .nullable("end_date", p.endDate).nullable("notes", p.notes).nullable("deleted_at", instant(p.deletedAt))
    fun body(p: PackingItemEntity) = JSONObject().put("packing_list_id", p.packingListId).put("clothing_item_id", p.clothingItemId)
        .put("is_packed", p.isPacked).nullable("packed_at", instant(p.packedAt)).nullable("deleted_at", instant(p.deletedAt))
    private fun JSONObject.number(key: String): Double? = if (isNull(key)) null else getDouble(key)
    private fun JSONObject.integer(key: String): Int? = if (isNull(key)) null else getInt(key)
    private fun JSONObject.num(key: String, value: Number?) = put(key,value ?: JSONObject.NULL)
    fun outfit(row: JSONObject,owner: String): OutfitEntity {
        require(row.getString("user_id")==owner)
        return OutfitEntity(owner,WardrobeRules.id(row.getString("id")),row.getString("title"),row.field("occasion"),
            row.integer("rating"),row.field("notes"),row.getInt("revision").also { require(it>0) },
            row.getString("created_at"),row.getString("updated_at"),instant(row.field("deleted_at")))
    }
    fun outfitItem(row: JSONObject,owner: String): OutfitItemEntity {
        require(row.getString("user_id")==owner)
        return OutfitItemEntity(owner,WardrobeRules.id(row.getString("id")),WardrobeRules.id(row.getString("outfit_id")),
            WardrobeRules.id(row.getString("clothing_item_id")),WardrobeRules.slot(row.getString("slot")),row.getInt("slot_position"),
            row.number("canvas_x"),row.number("canvas_y"),row.number("canvas_scale"),row.number("canvas_rotation"),row.integer("canvas_layer"),
            row.getInt("revision").also { require(it>0) },row.getString("created_at"),row.getString("updated_at"),instant(row.field("deleted_at")))
    }
    fun body(o: OutfitEntity) = JSONObject().put("title",o.title).nullable("occasion",o.occasion)
        .num("rating",o.rating).nullable("notes",o.notes).nullable("deleted_at",instant(o.deletedAt))
    fun body(l: OutfitItemEntity) = JSONObject().put("outfit_id",l.outfitId).put("clothing_item_id",l.clothingItemId)
        .put("slot",l.slot).put("slot_position",l.slotPosition).num("canvas_x",l.canvasX).num("canvas_y",l.canvasY)
        .num("canvas_scale",l.canvasScale).num("canvas_rotation",l.canvasRotation).num("canvas_layer",l.canvasLayer)
        .nullable("deleted_at",instant(l.deletedAt))
    // Equal desired content allows recovery after the server committed a request but the response was lost.
    fun same(a: JSONObject, b: JSONObject): Boolean = a.keys().asSequence().toSet() == b.keys().asSequence().toSet() &&
        a.keys().asSequence().all { key ->
            if (key == "deleted_at") instant(a.field(key)) == instant(b.field(key)) else a.opt(key) == b.opt(key)
        }
}

internal interface WardrobeRemote {
    suspend fun verify(owner: String)
    suspend fun request(owner: String, method: String, table: String, query: String, body: JSONObject? = null): JSONArray
}
internal class AuthenticatedWardrobeRemote(private val auth: AuthRepository) : WardrobeRemote {
    override suspend fun verify(owner: String) { auth.verifyForSync(owner) }
    override suspend fun request(owner: String, method: String, table: String, query: String, body: JSONObject?) =
        auth.wardrobeRequest(owner, method, table, query, body)
}
internal class WardrobeSync(private val remote: WardrobeRemote, private val db: WardrobeDatabase,
                            private val owner: String, private val photos: PhotoSync? = null) {
    private val dao = db.wardrobeDao()
    private val categoryTable = "clothing_categories"
    private val itemTable = "clothing_items"
    private val collectionTable = "seasonal_collections"
    private val membershipTable = "collection_items"
    private val outfitTable = "outfits"
    private val outfitItemTable = "outfit_items"
    private val planTable = "calendar_plans"
    private val packingListTable = "packing_lists"
    private val packingItemTable = "packing_items"
    private fun filter(id: String) = "user_id=eq.$owner&id=eq.$id"
    private suspend fun read(table: String, id: String): JSONObject? {
        val rows = remote.request(owner, "GET", table, "select=*&${filter(id)}")
        require(rows.length() <= 1)
        return if (rows.length() == 0) null else rows.getJSONObject(0).also {
            require(it.getString("user_id") == owner && it.getString("id") == id)
        }
    }
    private suspend fun write(table: String, id: String, revision: Int?, desired: JSONObject,
                              beforeWrite: suspend (JSONObject?) -> Unit = {},
                              remoteBody: (JSONObject) -> JSONObject): JSONObject {
        val existing = read(table, id)
        if (existing != null && WardrobeWire.same(desired, remoteBody(existing))) return existing
        if ((existing?.getInt("revision")) != revision) throw SyncConflict()
        beforeWrite(existing)
        val result = if (revision == null) {
            val insert = JSONObject(desired.toString()).put("id", id).put("user_id", owner)
            remote.request(owner, "POST", table, "select=*", insert)
        } else {
            remote.request(owner, "PATCH", table, "${filter(id)}&revision=eq.$revision&select=*", desired)
        }
        if (result.length() != 1) throw SyncConflict()
        return result.getJSONObject(0).also {
            require(it.getString("user_id") == owner && it.getString("id") == id)
            if (!WardrobeWire.same(desired, remoteBody(it))) throw SyncConflict()
        }
    }
    // Both a dirty-generation check and a transaction are needed: a later local edit must survive ACK.
    private suspend fun pushCategory(mark: PendingMutation) {
        val local = db.withTransaction {
            if (dao.pendingRecord(owner, mark.recordKind, mark.recordId) != mark) null
            else dao.findCategory(owner, mark.recordId) ?: error("Missing pending category")
        } ?: return
        val server = WardrobeWire.category(write(categoryTable, local.id, local.serverRevision, WardrobeWire.body(local)) {
            WardrobeWire.body(WardrobeWire.category(it, owner))
        }, owner)
        db.withTransaction {
            val current = dao.findCategory(owner, local.id) ?: error("Missing category")
            if (dao.acknowledge(owner, mark.recordKind, mark.recordId, mark.generation) == 1) dao.upsertCategory(server)
            else dao.upsertCategory(current.copy(serverRevision = server.serverRevision,
                serverCreatedAt = server.serverCreatedAt, serverUpdatedAt = server.serverUpdatedAt))
        }
    }
    private suspend fun pushItem(mark: PendingMutation) {
        val local = db.withTransaction {
            if (dao.pendingRecord(owner, mark.recordKind, mark.recordId) != mark) null
            else dao.findItem(owner, mark.recordId) ?: error("Missing pending item")
        } ?: return
        val server = WardrobeWire.item(write(itemTable, local.id, local.serverRevision, WardrobeWire.body(local), beforeWrite = { existing ->
            val path = local.photoStoragePath
            if (path != null && (existing == null || existing.optString("photo_storage_path") != path))
                requireNotNull(photos).ensureUploaded(local)
        }) {
            WardrobeWire.body(WardrobeWire.item(it, owner))
        }, owner)
        db.withTransaction {
            val current = dao.findItem(owner, local.id) ?: error("Missing clothing item")
            if (dao.acknowledge(owner, mark.recordKind, mark.recordId, mark.generation) == 1) dao.upsertItem(server)
            else dao.upsertItem(current.copy(serverRevision = server.serverRevision,
                serverCreatedAt = server.serverCreatedAt, serverUpdatedAt = server.serverUpdatedAt))
        }
    }
    private suspend fun pushCollection(mark: PendingMutation) {
        val local = db.withTransaction {
            if (dao.pendingRecord(owner, mark.recordKind, mark.recordId) != mark) null
            else dao.findCollection(owner, mark.recordId) ?: error("Missing pending collection")
        } ?: return
        val server = WardrobeWire.collection(write(collectionTable, local.id, local.serverRevision, WardrobeWire.body(local)) {
            WardrobeWire.body(WardrobeWire.collection(it, owner))
        }, owner)
        db.withTransaction {
            val current = dao.findCollection(owner, local.id) ?: error("Missing collection")
            if (dao.acknowledge(owner, mark.recordKind, mark.recordId, mark.generation) == 1) dao.upsertCollection(server)
            else dao.upsertCollection(current.copy(serverRevision = server.serverRevision, serverCreatedAt = server.serverCreatedAt, serverUpdatedAt = server.serverUpdatedAt))
        }
    }
    private suspend fun pushMembership(mark: PendingMutation) {
        val local = db.withTransaction {
            if (dao.pendingRecord(owner, mark.recordKind, mark.recordId) != mark) null
            else dao.findMembership(owner, mark.recordId) ?: error("Missing pending membership")
        } ?: return
        val server = WardrobeWire.membership(write(membershipTable, local.id, local.serverRevision, WardrobeWire.body(local)) {
            WardrobeWire.body(WardrobeWire.membership(it, owner))
        }, owner)
        db.withTransaction {
            val current = dao.findMembership(owner, local.id) ?: error("Missing membership")
            if (dao.acknowledge(owner, mark.recordKind, mark.recordId, mark.generation) == 1) dao.upsertMembership(server)
            else dao.upsertMembership(current.copy(serverRevision = server.serverRevision, serverCreatedAt = server.serverCreatedAt, serverUpdatedAt = server.serverUpdatedAt))
        }
    }
    private suspend fun pushOutfit(mark: PendingMutation) {
        val local = db.withTransaction {
            if (dao.pendingRecord(owner, mark.recordKind, mark.recordId) != mark) null
            else dao.findOutfit(owner, mark.recordId) ?: error("Missing pending outfit")
        } ?: return
        val server = WardrobeWire.outfit(write(outfitTable, local.id, local.serverRevision, WardrobeWire.body(local)) {
            WardrobeWire.body(WardrobeWire.outfit(it, owner))
        }, owner)
        db.withTransaction {
            val current = dao.findOutfit(owner, local.id) ?: error("Missing outfit")
            if (dao.acknowledge(owner, mark.recordKind, mark.recordId, mark.generation) == 1) dao.upsertOutfit(server)
            else dao.upsertOutfit(current.copy(serverRevision = server.serverRevision, serverCreatedAt = server.serverCreatedAt, serverUpdatedAt = server.serverUpdatedAt))
        }
    }
    private suspend fun pushOutfitItem(mark: PendingMutation) {
        val local = db.withTransaction {
            if (dao.pendingRecord(owner, mark.recordKind, mark.recordId) != mark) null
            else dao.findOutfitItem(owner, mark.recordId) ?: error("Missing pending outfit link")
        } ?: return
        val server = WardrobeWire.outfitItem(write(outfitItemTable, local.id, local.serverRevision, WardrobeWire.body(local)) {
            WardrobeWire.body(WardrobeWire.outfitItem(it, owner))
        }, owner)
        db.withTransaction {
            val current = dao.findOutfitItem(owner, local.id) ?: error("Missing outfit link")
            if (dao.acknowledge(owner, mark.recordKind, mark.recordId, mark.generation) == 1) dao.upsertOutfitItem(server)
            else dao.upsertOutfitItem(current.copy(serverRevision = server.serverRevision, serverCreatedAt = server.serverCreatedAt, serverUpdatedAt = server.serverUpdatedAt))
        }
    }
    private suspend fun pushPlan(mark:PendingMutation) {
        val local=db.withTransaction {
            if(dao.pendingRecord(owner,mark.recordKind,mark.recordId)!=mark) null
            else dao.findPlan(owner,mark.recordId) ?: error("Missing pending plan")
        } ?: return
        val server=WardrobeWire.plan(write(planTable,local.id,local.serverRevision,WardrobeWire.body(local)) {
            WardrobeWire.body(WardrobeWire.plan(it,owner))
        },owner)
        db.withTransaction {
            val current=dao.findPlan(owner,local.id) ?: error("Missing plan")
            if(dao.acknowledge(owner,mark.recordKind,mark.recordId,mark.generation)==1) dao.upsertPlan(server)
            else dao.upsertPlan(current.copy(serverRevision=server.serverRevision,serverCreatedAt=server.serverCreatedAt,serverUpdatedAt=server.serverUpdatedAt))
        }
    }
    private suspend fun pushPackingList(mark: PendingMutation) {
        val local = db.withTransaction {
            if (dao.pendingRecord(owner, mark.recordKind, mark.recordId) != mark) null
            else dao.findPackingList(owner, mark.recordId) ?: error("Missing pending packing_list")
        } ?: return
        val server = WardrobeWire.packingList(write(packingListTable, local.id, local.serverRevision, WardrobeWire.body(local)) {
            WardrobeWire.body(WardrobeWire.packingList(it, owner))
        }, owner)
        db.withTransaction {
            val current = dao.findPackingList(owner, local.id) ?: error("Missing packing_list")
            if (dao.acknowledge(owner, mark.recordKind, mark.recordId, mark.generation) == 1) dao.upsertPackingList(server)
            else dao.upsertPackingList(current.copy(serverRevision = server.serverRevision, serverCreatedAt = server.serverCreatedAt, serverUpdatedAt = server.serverUpdatedAt))
        }
    }
    private suspend fun pushPackingItem(mark: PendingMutation) {
        val local = db.withTransaction {
            if (dao.pendingRecord(owner, mark.recordKind, mark.recordId) != mark) null
            else dao.findPackingItem(owner, mark.recordId) ?: error("Missing pending packing_item")
        } ?: return
        val server = WardrobeWire.packingItem(write(packingItemTable, local.id, local.serverRevision, WardrobeWire.body(local)) {
            WardrobeWire.body(WardrobeWire.packingItem(it, owner))
        }, owner)
        db.withTransaction {
            val current = dao.findPackingItem(owner, local.id) ?: error("Missing packing_item")
            if (dao.acknowledge(owner, mark.recordKind, mark.recordId, mark.generation) == 1) dao.upsertPackingItem(server)
            else dao.upsertPackingItem(current.copy(serverRevision = server.serverRevision, serverCreatedAt = server.serverCreatedAt, serverUpdatedAt = server.serverUpdatedAt))
        }
    }
    private suspend fun pull(table: String) {
        var after: String? = null
        while (true) {
            coroutineContext.ensureActive()
            val cursor = after?.let { "&id=gt.$it" }.orEmpty()
            val rows = remote.request(owner, "GET", table, "select=*&user_id=eq.$owner&order=id.asc&limit=100$cursor")
            if (rows.length() == 0) return
            db.withTransaction {
                for (n in 0 until rows.length()) {
                    val row = rows.getJSONObject(n)
                    val id = WardrobeRules.id(row.getString("id"))
                    require(row.getString("user_id") == owner)
                    val kind = when(table) {
                        categoryTable -> "category"
                        itemTable -> "item"
                        collectionTable -> "collection"
                        membershipTable -> "collection_item"
                        outfitTable -> "outfit"
                        outfitItemTable -> "outfit_item"
                        planTable -> "plan"
                        packingListTable -> "packing_list"
                        packingItemTable -> "packing_item"
                        else -> error("Unknown table")
                    }
                    if (dao.pendingRecord(owner, kind, id) != null) continue
                    if (kind == "category") {
                        val server = WardrobeWire.category(row, owner)
                        val previous = dao.findCategory(owner, id)
                        if ((previous?.serverRevision ?: 0) <= requireNotNull(server.serverRevision)) dao.upsertCategory(server)
                    } else if (kind == "collection") {
                        val server = WardrobeWire.collection(row, owner)
                        if ((dao.findCollection(owner,id)?.serverRevision ?: 0) <= requireNotNull(server.serverRevision)) dao.upsertCollection(server)
                    } else if (kind == "collection_item") {
                        val server = WardrobeWire.membership(row, owner)
                        if ((dao.findMembership(owner,id)?.serverRevision ?: 0) <= requireNotNull(server.serverRevision)) dao.upsertMembership(server)
                    } else if (kind == "outfit") {
                        val server = WardrobeWire.outfit(row,owner)
                        if ((dao.findOutfit(owner,id)?.serverRevision ?: 0) <= requireNotNull(server.serverRevision)) dao.upsertOutfit(server)
                    } else if (kind == "plan") {
                        val server=WardrobeWire.plan(row,owner)
                        if((dao.findPlan(owner,id)?.serverRevision ?: 0)<=requireNotNull(server.serverRevision)) dao.upsertPlan(server)
                    } else if (kind == "packing_list") {
                        val server = WardrobeWire.packingList(row, owner)
                        if ((dao.findPackingList(owner, id)?.serverRevision ?: 0) <= requireNotNull(server.serverRevision)) dao.upsertPackingList(server)
                    } else if (kind == "packing_item") {
                        val server = WardrobeWire.packingItem(row, owner)
                        if ((dao.findPackingItem(owner, id)?.serverRevision ?: 0) <= requireNotNull(server.serverRevision)) dao.upsertPackingItem(server)
                    } else if (kind == "outfit_item") {
                        val server = WardrobeWire.outfitItem(row,owner)
                        if ((dao.findOutfitItem(owner,id)?.serverRevision ?: 0) <= requireNotNull(server.serverRevision)) dao.upsertOutfitItem(server)
                    } else {
                        val server = WardrobeWire.item(row, owner)
                        val previous = dao.findItem(owner, id)
                        if ((previous?.serverRevision ?: 0) <= requireNotNull(server.serverRevision)) dao.upsertItem(server)
                    }
                }
            }
            val next = WardrobeRules.id(rows.getJSONObject(rows.length()-1).getString("id"))
            after?.let { require(next > it) }
            after = next
        }
    }
    suspend fun run(): Boolean {
        remote.verify(owner)
        pull(categoryTable)
        pull(itemTable)
        pull(collectionTable)
        pull(membershipTable)
        pull(outfitTable)
        pull(outfitItemTable)
        pull(planTable)
        pull(packingListTable)
        pull(packingItemTable)
        // Remote parent tombstones may arrive independently of their children.
        // Archive orphaned links without dropping unacknowledged edits or revision information.
        db.withTransaction {
            for (entry in dao.orphanedPackingItems(owner)) {
                dao.upsertPackingItem(entry.copy(deletedAt = java.time.Instant.now().truncatedTo(ChronoUnit.MICROS).toString()))
                dao.putPending(PendingMutation(owner, "packing_item", entry.id, java.util.UUID.randomUUID().toString(), System.currentTimeMillis()))
            }
        }
        val pending = dao.pending(owner)
        // Categories must exist before dependent items, including an unsynced deleted category.
        // Category tombstones are permitted by the server and its FK remains intact.
        var conflict = false
        // Parents before children. Archive membership tombstones before active insertions
        // so removing and re-adding a garment offline does not violate the unique active pair index.
        val ordered = pending.map { mark ->
            val order = when(mark.recordKind) {
                "category" -> 0
                "item" -> 1
                "collection" -> if (dao.findCollection(owner, mark.recordId)?.deletedAt != null) 2 else 3
                "collection_item" -> if (dao.findMembership(owner, mark.recordId)?.deletedAt != null) 4 else 5
                "outfit" -> 6
                "outfit_item" -> if (dao.findOutfitItem(owner,mark.recordId)?.deletedAt != null) 7 else 8
                "plan" -> dao.findPlan(owner,mark.recordId).let { if(it?.deletedAt!=null) 9 else if(it?.serverRevision!=null) 10 else 11 }
                "packing_list" -> 12
                "packing_item" -> if (dao.findPackingItem(owner, mark.recordId)?.deletedAt != null) 13 else 14
                else -> 15
            }
            mark to order
        }.sortedBy { it.second }.map { it.first }
        for (mark in ordered) {
            coroutineContext.ensureActive()
            try {
                when (mark.recordKind) {
                    "category" -> pushCategory(mark)
                    "item" -> pushItem(mark)
                    "collection" -> pushCollection(mark)
                    "collection_item" -> pushMembership(mark)
                    "outfit" -> pushOutfit(mark)
                    "outfit_item" -> pushOutfitItem(mark)
                    "plan" -> pushPlan(mark)
                    "packing_list" -> pushPackingList(mark)
                    "packing_item" -> pushPackingItem(mark)
                    else -> error("Unknown mutation")
                }
            } catch (_: SyncConflict) { conflict = true }
            catch (e: ApiFailure) {
                // Unique / FK conflicts must remain pending; never blindly overwrite the server.
                if (e.status == 409 || e.code in setOf("23505", "23503")) conflict = true else throw e
            }
        }
        // Cache authenticated images after metadata sync; retry failures without discarding records.
        if (photos != null) for (item in dao.activePhotos(owner)) {
            coroutineContext.ensureActive()
            photos.cache(item)
        }
        return !conflict
    }
}
