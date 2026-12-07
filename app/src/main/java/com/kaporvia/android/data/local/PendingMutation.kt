package com.kaporvia.android.data.local

import androidx.room.Entity

/** One durable dirty marker per owner/record. The current entity is the desired state. */
@Entity(tableName = "wardrobe_outbox", primaryKeys = ["userId", "recordKind", "recordId"])
internal data class PendingMutation(
    val userId: String,
    val recordKind: String,
    val recordId: String,
    val generation: String,
    val queuedAt: Long
)
