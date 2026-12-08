package com.kaporvia.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
internal interface WardrobeDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCategory(category: ClothingCategoryEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertItem(item: ClothingItemEntity)

    @Update
    suspend fun updateCategory(category: ClothingCategoryEntity): Int

    @Update
    suspend fun updateItem(item: ClothingItemEntity): Int

    @Query("SELECT * FROM clothing_categories WHERE userId = :owner AND deletedAt IS NULL ORDER BY name COLLATE NOCASE, id")
    fun observeCategories(owner: String): Flow<List<ClothingCategoryEntity>>

    @Query("SELECT * FROM clothing_items WHERE userId = :owner AND deletedAt IS NULL ORDER BY name COLLATE NOCASE, id")
    fun observeItems(owner: String): Flow<List<ClothingItemEntity>>

    // Retain tombstones for the subsequent synchronization layer.
    @Query("SELECT * FROM clothing_items WHERE userId = :owner AND id = :id LIMIT 1")
    suspend fun findItem(owner: String, id: String): ClothingItemEntity?

    @Query("SELECT * FROM clothing_categories WHERE userId = :owner AND id = :id LIMIT 1")
    suspend fun findCategory(owner: String, id: String): ClothingCategoryEntity?
    @Query("SELECT * FROM clothing_categories WHERE userId = :owner AND deletedAt IS NULL")
    suspend fun activeCategories(owner: String): List<ClothingCategoryEntity>

    @Query("SELECT * FROM clothing_items WHERE userId = :owner AND deletedAt IS NULL AND photoStoragePath IS NOT NULL")
    suspend fun activePhotos(owner: String): List<ClothingItemEntity>

    @Query("SELECT COUNT(*) FROM clothing_items WHERE userId = :owner AND categoryId = :categoryId AND deletedAt IS NULL")
    suspend fun activeItemCount(owner: String, categoryId: String): Int

    @Upsert
    suspend fun putPending(mutation: PendingMutation)

    @Query("SELECT * FROM wardrobe_outbox WHERE userId = :owner ORDER BY queuedAt, recordKind, recordId")
    suspend fun pending(owner: String): List<PendingMutation>

    @Query("SELECT * FROM wardrobe_outbox WHERE userId = :owner AND recordKind = :kind AND recordId = :id LIMIT 1")
    suspend fun pendingRecord(owner: String, kind: String, id: String): PendingMutation?

    @Query("DELETE FROM wardrobe_outbox WHERE userId = :owner AND recordKind = :kind AND recordId = :id AND generation = :generation")
    suspend fun acknowledge(owner: String, kind: String, id: String, generation: String): Int

    @Upsert
    suspend fun upsertCategory(category: ClothingCategoryEntity)

    @Upsert
    suspend fun upsertItem(item: ClothingItemEntity)

    @Query("SELECT * FROM seasonal_collections WHERE userId = :owner AND deletedAt IS NULL ORDER BY title COLLATE NOCASE, id")
    fun observeCollections(owner: String): Flow<List<CollectionEntity>>

    @Query("SELECT * FROM collection_items WHERE userId = :owner AND deletedAt IS NULL ORDER BY id")
    fun observeMemberships(owner: String): Flow<List<CollectionItemEntity>>

    @Query("SELECT * FROM seasonal_collections WHERE userId = :owner AND deletedAt IS NULL")
    suspend fun activeCollections(owner: String): List<CollectionEntity>

    @Query("SELECT * FROM seasonal_collections WHERE userId = :owner AND id = :id LIMIT 1")
    suspend fun findCollection(owner: String, id: String): CollectionEntity?

    @Query("SELECT * FROM collection_items WHERE userId = :owner AND id = :id LIMIT 1")
    suspend fun findMembership(owner: String, id: String): CollectionItemEntity?

    @Query("SELECT * FROM collection_items WHERE userId = :owner AND collectionId = :id AND deletedAt IS NULL")
    suspend fun activeMemberships(owner: String, id: String): List<CollectionItemEntity>

    @Query("SELECT * FROM collection_items WHERE userId = :owner AND clothingItemId = :id AND deletedAt IS NULL")
    suspend fun membershipsOfItem(owner: String, id: String): List<CollectionItemEntity>

    @Upsert
    suspend fun upsertCollection(collection: CollectionEntity)

    @Upsert
    suspend fun upsertMembership(membership: CollectionItemEntity)

    @Query("SELECT * FROM outfits WHERE userId = :owner AND deletedAt IS NULL ORDER BY title COLLATE NOCASE, id")
    fun observeOutfits(owner: String): Flow<List<OutfitEntity>>

    @Query("SELECT * FROM outfit_items WHERE userId = :owner AND deletedAt IS NULL ORDER BY id")
    fun observeOutfitItems(owner: String): Flow<List<OutfitItemEntity>>

    @Query("SELECT * FROM outfits WHERE userId = :owner AND id = :id LIMIT 1")
    suspend fun findOutfit(owner: String, id: String): OutfitEntity?

    @Query("SELECT * FROM outfit_items WHERE userId = :owner AND id = :id LIMIT 1")
    suspend fun findOutfitItem(owner: String, id: String): OutfitItemEntity?

    @Query("SELECT * FROM outfit_items WHERE userId = :owner AND outfitId = :id AND deletedAt IS NULL")
    suspend fun activeOutfitItems(owner: String,id: String): List<OutfitItemEntity>

    @Query("SELECT * FROM outfit_items WHERE userId = :owner AND clothingItemId = :id AND deletedAt IS NULL")
    suspend fun outfitsOfItem(owner: String,id: String): List<OutfitItemEntity>

    @Upsert
    suspend fun upsertOutfit(outfit: OutfitEntity)

    @Upsert
    suspend fun upsertOutfitItem(link: OutfitItemEntity)

    @Query("SELECT COUNT(*) FROM wardrobe_outbox WHERE userId = :owner")
    fun observePendingCount(owner: String): Flow<Int>
    @Query("SELECT * FROM calendar_plans WHERE userId=:owner AND deletedAt IS NULL ORDER BY wearDate,id")
    fun observePlans(owner:String): Flow<List<CalendarPlanEntity>>
    @Query("SELECT * FROM calendar_plans WHERE userId=:owner")
    suspend fun allPlans(owner:String): List<CalendarPlanEntity>
    @Query("SELECT * FROM calendar_plans WHERE userId=:owner AND id=:id LIMIT 1")
    suspend fun findPlan(owner:String,id:String):CalendarPlanEntity?
    @Query("SELECT * FROM calendar_plans WHERE userId=:owner AND wearDate=:date AND deletedAt IS NULL LIMIT 1")
    suspend fun planForDay(owner:String,date:String):CalendarPlanEntity?
    @Query("SELECT * FROM calendar_plans WHERE userId=:owner AND outfitId=:id AND deletedAt IS NULL")
    suspend fun plansOfOutfit(owner:String,id:String):List<CalendarPlanEntity>
    @Upsert
    suspend fun upsertPlan(plan:CalendarPlanEntity)

    @Query("SELECT * FROM packing_lists WHERE userId=:owner AND deletedAt IS NULL ORDER BY startDate IS NULL, startDate, title COLLATE NOCASE, id")
    fun observePackingLists(owner: String): Flow<List<PackingListEntity>>
    @Query("SELECT * FROM packing_items WHERE userId=:owner AND deletedAt IS NULL ORDER BY id")
    fun observePackingItems(owner: String): Flow<List<PackingItemEntity>>
    @Query("SELECT * FROM packing_lists WHERE userId=:owner AND id=:id LIMIT 1")
    suspend fun findPackingList(owner: String, id: String): PackingListEntity?
    @Query("SELECT * FROM packing_items WHERE userId=:owner AND id=:id LIMIT 1")
    suspend fun findPackingItem(owner: String, id: String): PackingItemEntity?
    @Query("SELECT * FROM packing_items WHERE userId=:owner AND packingListId=:id AND deletedAt IS NULL")
    suspend fun activePackingItems(owner: String, id: String): List<PackingItemEntity>
    @Query("SELECT * FROM packing_items WHERE userId=:owner AND clothingItemId=:id AND deletedAt IS NULL")
    suspend fun packingItemsOfClothing(owner: String, id: String): List<PackingItemEntity>
    @Query("SELECT p.* FROM packing_items p JOIN packing_lists l ON p.userId=l.userId AND p.packingListId=l.id JOIN clothing_items c ON p.userId=c.userId AND p.clothingItemId=c.id WHERE p.userId=:owner AND p.deletedAt IS NULL AND (l.deletedAt IS NOT NULL OR c.deletedAt IS NOT NULL)")
    suspend fun orphanedPackingItems(owner: String): List<PackingItemEntity>
    @Upsert
    suspend fun upsertPackingList(trip: PackingListEntity)
    @Upsert
    suspend fun upsertPackingItem(entry: PackingItemEntity)
}
