package com.kaporvia.android.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import java.util.UUID

@Database(
    entities = [ClothingCategoryEntity::class, ClothingItemEntity::class],
    version = 1,
    exportSchema = true
)
internal abstract class WardrobeDatabase : RoomDatabase() {
    abstract fun wardrobeDao(): WardrobeDao

    companion object {
        // Caller must supply the authenticated account ID, and own/close the instance.
        // No destructive migration fallback: preserve users' data when upgrading.
        internal fun databaseName(ownerId: String): String {
            val canonical = UUID.fromString(ownerId).toString()
            require(canonical == ownerId.lowercase()) { "Invalid account ID" }
            return "wardrobe-$canonical.db"
        }

        fun open(context: Context, ownerId: String): WardrobeDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                WardrobeDatabase::class.java,
                databaseName(ownerId)
            ).build()
    }
}
