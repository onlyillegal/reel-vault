package com.onlyillegal.reelvault.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ReelDao {

    @Query("SELECT * FROM reels WHERE category = :category ORDER BY createdAt DESC")
    fun observeByCategory(category: VaultCategory): Flow<List<ReelEntity>>

    @Query("SELECT * FROM reels WHERE category = :category ORDER BY createdAt DESC LIMIT :limit")
    fun observeByCategoryLimit(category: VaultCategory, limit: Int): Flow<List<ReelEntity>>

    @Query("SELECT COUNT(*) FROM reels WHERE category = :category")
    fun observeCountByCategory(category: VaultCategory): Flow<Int>

    @Query("SELECT * FROM reels WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ReelEntity?

    @Query("SELECT * FROM reels WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<ReelEntity>

    @Query("SELECT * FROM reels WHERE sourceUrl = :url LIMIT 1")
    suspend fun findBySourceUrl(url: String): ReelEntity?

    @Query("SELECT * FROM reels WHERE category = :category")
    suspend fun getByCategory(category: VaultCategory): List<ReelEntity>

    @Query("SELECT * FROM reels")
    suspend fun getAll(): List<ReelEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(reel: ReelEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(reels: List<ReelEntity>)

    @Update
    suspend fun update(reel: ReelEntity)

    @Query("UPDATE reels SET title = :title, tags = :tags WHERE id = :id")
    suspend fun updateTitleAndTags(id: String, title: String, tags: String)

    @Query("UPDATE reels SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun setFavorite(id: String, isFavorite: Boolean)

    @Query("UPDATE reels SET isWatched = 1 WHERE id = :id")
    suspend fun markWatched(id: String)

    @Query("UPDATE reels SET savedToGallery = :saved WHERE id = :id")
    suspend fun setSavedToGallery(id: String, saved: Boolean)

    @Query("UPDATE reels SET lastPositionMs = :positionMs WHERE id = :id")
    suspend fun updateLastPosition(id: String, positionMs: Long)

    @Query("UPDATE reels SET width = :width, height = :height WHERE id = :id")
    suspend fun updateDimensions(id: String, width: Int, height: Int)

    @Query(
        """
        UPDATE reels
        SET category = :category, localVideoPath = :mediaPath, thumbPath = :thumbPath,
            carouselPaths = :carouselPaths
        WHERE id = :id
        """
    )
    suspend fun moveCategory(
        id: String,
        category: VaultCategory,
        mediaPath: String,
        thumbPath: String,
        carouselPaths: String
    )

    @Delete
    suspend fun delete(reel: ReelEntity)

    @Query("DELETE FROM reels WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM reels WHERE category = :category")
    suspend fun deleteByCategory(category: VaultCategory)
}
