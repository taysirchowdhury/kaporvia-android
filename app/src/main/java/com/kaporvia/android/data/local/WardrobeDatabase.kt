package com.kaporvia.android.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID

@Database(
    entities = [ClothingCategoryEntity::class, ClothingItemEntity::class, PendingMutation::class],
    version = 2,
    exportSchema = true
)
internal abstract class WardrobeDatabase : RoomDatabase() {
    abstract fun wardrobeDao(): WardrobeDao

    companion object {
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `wardrobe_outbox` (`userId` TEXT NOT NULL, `recordKind` TEXT NOT NULL, `recordId` TEXT NOT NULL, `generation` TEXT NOT NULL, `queuedAt` INTEGER NOT NULL, PRIMARY KEY(`userId`, `recordKind`, `recordId`))")
                // Preserve any pre-existing local-only records; acknowledged server rows need no initial upload.
                for ((table, kind) in listOf("clothing_categories" to "category", "clothing_items" to "item")) {
                    db.execSQL("INSERT INTO wardrobe_outbox (userId, recordKind, recordId, generation, queuedAt) SELECT userId, '$kind', id, lower(hex(randomblob(16))), 0 FROM $table WHERE serverRevision IS NULL")
                }
            }
        }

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
            ).addMigrations(MIGRATION_1_2).enableMultiInstanceInvalidation().build()
    }
}
