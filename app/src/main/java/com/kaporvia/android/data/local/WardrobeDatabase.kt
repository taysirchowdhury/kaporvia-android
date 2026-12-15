package com.kaporvia.android.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID

@Database(
    entities = [ClothingCategoryEntity::class, ClothingItemEntity::class, PendingMutation::class, CollectionEntity::class, CollectionItemEntity::class, OutfitEntity::class, OutfitItemEntity::class, CalendarPlanEntity::class, PackingListEntity::class, PackingItemEntity::class],
    version = 6,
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

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `seasonal_collections` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `title` TEXT NOT NULL, `seasonLabel` TEXT, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `collection_items` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `collectionId` TEXT NOT NULL, `clothingItemId` TEXT NOT NULL, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`), FOREIGN KEY(`userId`, `collectionId`) REFERENCES `seasonal_collections`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION, FOREIGN KEY(`userId`, `clothingItemId`) REFERENCES `clothing_items`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_collection_items_userId_collectionId` ON `collection_items` (`userId`, `collectionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_collection_items_userId_clothingItemId` ON `collection_items` (`userId`, `clothingItemId`)")
            }
        }

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `outfits` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `title` TEXT NOT NULL, `occasion` TEXT, `rating` INTEGER, `notes` TEXT, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `outfit_items` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `outfitId` TEXT NOT NULL, `clothingItemId` TEXT NOT NULL, `slot` TEXT NOT NULL, `slotPosition` INTEGER NOT NULL, `canvasX` REAL, `canvasY` REAL, `canvasScale` REAL, `canvasRotation` REAL, `canvasLayer` INTEGER, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`), FOREIGN KEY(`userId`, `outfitId`) REFERENCES `outfits`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION, FOREIGN KEY(`userId`, `clothingItemId`) REFERENCES `clothing_items`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_outfit_items_userId_outfitId` ON `outfit_items` (`userId`, `outfitId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_outfit_items_userId_clothingItemId` ON `outfit_items` (`userId`, `clothingItemId`)")
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `calendar_plans` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `outfitId` TEXT NOT NULL, `wearDate` TEXT NOT NULL, `note` TEXT, `reminderEnabled` INTEGER NOT NULL, `reminderAt` TEXT, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`), FOREIGN KEY(`userId`, `outfitId`) REFERENCES `outfits`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_calendar_plans_userId_outfitId` ON `calendar_plans` (`userId`, `outfitId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_calendar_plans_userId_wearDate` ON `calendar_plans` (`userId`, `wearDate`)")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `packing_lists` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `title` TEXT NOT NULL, `startDate` TEXT, `endDate` TEXT, `notes` TEXT, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_packing_lists_userId_startDate` ON `packing_lists` (`userId`, `startDate`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `packing_items` (`userId` TEXT NOT NULL, `id` TEXT NOT NULL, `packingListId` TEXT NOT NULL, `clothingItemId` TEXT NOT NULL, `isPacked` INTEGER NOT NULL, `packedAt` TEXT, `serverRevision` INTEGER, `serverCreatedAt` TEXT, `serverUpdatedAt` TEXT, `deletedAt` TEXT, PRIMARY KEY(`userId`, `id`), FOREIGN KEY(`userId`, `packingListId`) REFERENCES `packing_lists`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION, FOREIGN KEY(`userId`, `clothingItemId`) REFERENCES `clothing_items`(`userId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_packing_items_userId_packingListId` ON `packing_items` (`userId`, `packingListId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_packing_items_userId_clothingItemId` ON `packing_items` (`userId`, `clothingItemId`)")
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
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).enableMultiInstanceInvalidation().build()
    }
}
