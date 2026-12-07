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
                    val kind = if (table == categoryTable) "category" else "item"
                    if (dao.pendingRecord(owner, kind, id) != null) continue
                    if (kind == "category") {
                        val server = WardrobeWire.category(row, owner)
                        val previous = dao.findCategory(owner, id)
                        if ((previous?.serverRevision ?: 0) <= requireNotNull(server.serverRevision)) dao.upsertCategory(server)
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
        val pending = dao.pending(owner)
        // Categories must exist before dependent items, including an unsynced deleted category.
        // Category tombstones are permitted by the server and its FK remains intact.
        var conflict = false
        for (mark in pending.sortedBy { if (it.recordKind == "category") 0 else 1 }) {
            coroutineContext.ensureActive()
            try {
                when (mark.recordKind) {
                    "category" -> pushCategory(mark)
                    "item" -> pushItem(mark)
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
