package com.kaporvia.android.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(tableName = "outfits", primaryKeys = ["userId", "id"])
internal data class OutfitEntity(
    val userId: String, val id: String, val title: String, val occasion: String? = null,
    val rating: Int? = null, val notes: String? = null, val serverRevision: Int? = null,
    val serverCreatedAt: String? = null, val serverUpdatedAt: String? = null, val deletedAt: String? = null
)

@Entity(tableName = "outfit_items", primaryKeys = ["userId", "id"],
    foreignKeys = [
        ForeignKey(entity = OutfitEntity::class, parentColumns = ["userId", "id"], childColumns = ["userId", "outfitId"]),
        ForeignKey(entity = ClothingItemEntity::class, parentColumns = ["userId", "id"], childColumns = ["userId", "clothingItemId"])
    ], indices = [Index(value = ["userId", "outfitId"]), Index(value = ["userId", "clothingItemId"])])
internal data class OutfitItemEntity(
    val userId: String, val id: String, val outfitId: String, val clothingItemId: String,
    val slot: String, val slotPosition: Int, val canvasX: Double? = null, val canvasY: Double? = null,
    val canvasScale: Double? = null, val canvasRotation: Double? = null, val canvasLayer: Int? = null,
    val serverRevision: Int? = null, val serverCreatedAt: String? = null,
    val serverUpdatedAt: String? = null, val deletedAt: String? = null
)
