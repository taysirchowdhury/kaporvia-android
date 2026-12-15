package com.kaporvia.android.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(tableName = "packing_lists", primaryKeys = ["userId", "id"],
    indices = [Index(value = ["userId", "startDate"])])
internal data class PackingListEntity(
    val userId: String, val id: String, val title: String,
    val startDate: String? = null, val endDate: String? = null, val notes: String? = null,
    val serverRevision: Int? = null, val serverCreatedAt: String? = null,
    val serverUpdatedAt: String? = null, val deletedAt: String? = null
)

@Entity(tableName = "packing_items", primaryKeys = ["userId", "id"],
    foreignKeys = [
        ForeignKey(entity = PackingListEntity::class, parentColumns = ["userId", "id"], childColumns = ["userId", "packingListId"]),
        ForeignKey(entity = ClothingItemEntity::class, parentColumns = ["userId", "id"], childColumns = ["userId", "clothingItemId"])
    ], indices = [Index(value = ["userId", "packingListId"]), Index(value = ["userId", "clothingItemId"])])
internal data class PackingItemEntity(
    val userId: String, val id: String, val packingListId: String, val clothingItemId: String,
    val isPacked: Boolean = false, val packedAt: String? = null,
    val serverRevision: Int? = null, val serverCreatedAt: String? = null,
    val serverUpdatedAt: String? = null, val deletedAt: String? = null
)
