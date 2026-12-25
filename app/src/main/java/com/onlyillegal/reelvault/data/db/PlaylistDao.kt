package com.onlyillegal.reelvault.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {

    @Query("SELECT * FROM playlists WHERE category = :category ORDER BY createdAt ASC")
    fun observeByCategory(category: VaultCategory): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE category = :category ORDER BY createdAt ASC")
    suspend fun getByCategory(category: VaultCategory): List<PlaylistEntity>

    @Query("SELECT * FROM playlists ORDER BY createdAt ASC")
    suspend fun getAll(): List<PlaylistEntity>

    @Query(
        """
        SELECT pi.* FROM playlist_items pi
        INNER JOIN playlists p ON p.id = pi.playlistId
        WHERE p.category = :category
        ORDER BY pi.position ASC
        """
    )
    fun observeCrossRefsByCategory(category: VaultCategory): Flow<List<PlaylistItemCrossRef>>

    @Query("SELECT * FROM playlist_items ORDER BY position ASC")
    suspend fun getAllCrossRefs(): List<PlaylistItemCrossRef>

    @Query("SELECT MAX(position) FROM playlist_items WHERE playlistId = :playlistId")
    suspend fun getMaxPosition(playlistId: String): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity)

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: String, name: String)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId")
    suspend fun deleteCrossRefsForPlaylist(playlistId: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylistById(playlistId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCrossRef(ref: PlaylistItemCrossRef)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCrossRefs(refs: List<PlaylistItemCrossRef>)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND reelId = :reelId")
    suspend fun removeCrossRef(playlistId: String, reelId: String)

    @Query("DELETE FROM playlist_items WHERE reelId = :reelId")
    suspend fun removeReelFromAllPlaylists(reelId: String)

    @Query("DELETE FROM playlist_items WHERE reelId IN (:reelIds)")
    suspend fun removeReelsFromAllPlaylists(reelIds: List<String>)

    @Query(
        """
        DELETE FROM playlist_items
        WHERE playlistId IN (SELECT id FROM playlists WHERE category = :category)
        """
    )
    suspend fun deleteCrossRefsByCategory(category: VaultCategory)

    @Query("DELETE FROM playlists WHERE category = :category")
    suspend fun deletePlaylistsByCategory(category: VaultCategory)
}
