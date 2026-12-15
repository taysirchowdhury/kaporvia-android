package com.kaporvia.android.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(tableName = "seasonal_collections", primaryKeys = ["userId", "id"])
internal data class CollectionEntity(
    val userId: String, val id: String, val title: String, val seasonLabel: String? = null,
    val serverRevision: Int? = null, val serverCreatedAt: String? = null,
    val serverUpdatedAt: String? = null, val deletedAt: String? = null
)

@Entity(tableName = "collection_items", primaryKeys = ["userId", "id"],
    foreignKeys = [
        ForeignKey(entity = CollectionEntity::class, parentColumns = ["userId", "id"], childColumns = ["userId", "collectionId"]),
        ForeignKey(entity = ClothingItemEntity::class, parentColumns = ["userId", "id"], childColumns = ["userId", "clothingItemId"])
    ], indices = [Index(value = ["userId", "collectionId"]), Index(value = ["userId", "clothingItemId"])])
internal data class CollectionItemEntity(
    val userId: String, val id: String, val collectionId: String, val clothingItemId: String,
    val serverRevision: Int? = null, val serverCreatedAt: String? = null,
    val serverUpdatedAt: String? = null, val deletedAt: String? = null
)
