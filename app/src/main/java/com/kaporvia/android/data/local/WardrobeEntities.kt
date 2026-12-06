package com.kaporvia.android.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

// Remote revision is null until a new local record is acknowledged by Supabase.
// Server timestamps are retained as received; device time is not a server revision.
@Entity(tableName = "clothing_categories", primaryKeys = ["userId", "id"])
internal data class ClothingCategoryEntity(
    val userId: String,
    val id: String,
    val name: String,
    val slotKind: String,
    val serverRevision: Int? = null,
    val serverCreatedAt: String? = null,
    val serverUpdatedAt: String? = null,
    val deletedAt: String? = null
)

@Entity(
    tableName = "clothing_items",
    primaryKeys = ["userId", "id"],
    foreignKeys = [ForeignKey(
        entity = ClothingCategoryEntity::class,
        parentColumns = ["userId", "id"],
        childColumns = ["userId", "categoryId"],
        onDelete = ForeignKey.NO_ACTION
    )],
    indices = [Index(value = ["userId", "categoryId"])]
)
internal data class ClothingItemEntity(
    val userId: String,
    val id: String,
    val categoryId: String,
    val name: String,
    val primaryColor: String? = null,
    val colorHex: String? = null,
    val occasion: String? = null,
    val brand: String? = null,
    val notes: String? = null,
    val photoStoragePath: String? = null,
    val serverRevision: Int? = null,
    val serverCreatedAt: String? = null,
    val serverUpdatedAt: String? = null,
    val deletedAt: String? = null
)
