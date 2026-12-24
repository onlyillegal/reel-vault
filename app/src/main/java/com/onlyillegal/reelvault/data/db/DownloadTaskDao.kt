package com.onlyillegal.reelvault.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadTaskDao {

    @Query("SELECT * FROM download_tasks WHERE status != 'COMPLETED' ORDER BY createdAt DESC LIMIT 40")
    fun observeActiveAndFailed(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: DownloadTaskEntity)

    @Query(
        """
        UPDATE download_tasks
        SET status = :status, progress = :progress, etaSeconds = :etaSeconds,
            title = CASE WHEN :title != '' THEN :title ELSE title END,
            errorMessage = :errorMessage,
            errorLog = :errorLog,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateProgress(
        id: String,
        status: DownloadStatus,
        progress: Float,
        etaSeconds: Long,
        title: String,
        errorMessage: String?,
        errorLog: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE download_tasks SET workId = :workId, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateWorkId(id: String, workId: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM download_tasks WHERE status = 'COMPLETED' OR status = 'FAILED'")
    suspend fun clearFinished()
}
