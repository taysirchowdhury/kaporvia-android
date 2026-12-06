package com.kaporvia.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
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
}
