package app.joshlabs.phonexfer.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos WHERE status = :status ORDER BY dateTaken DESC")
    fun observeByStatus(status: String): Flow<List<PhotoRecord>>

    @Query("SELECT COUNT(*) FROM photos WHERE status = :status")
    fun observeCount(status: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE status = :status")
    suspend fun count(status: String): Int

    @Query("SELECT * FROM photos WHERE status = 'pending' ORDER BY dateTaken ASC LIMIT 1")
    suspend fun nextPending(): PhotoRecord?

    @Query("SELECT mediaId FROM photos")
    suspend fun allIds(): List<Long>

    @Query("SELECT * FROM photos WHERE mediaId = :id")
    suspend fun get(id: Long): PhotoRecord?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(row: PhotoRecord): Long

    @Update
    suspend fun update(row: PhotoRecord)

    @Query(
        "UPDATE photos SET status = :status, lastError = :error, sha256 = COALESCE(:sha256, sha256) WHERE mediaId = :id",
    )
    suspend fun setStatus(id: Long, status: String, error: String?, sha256: String? = null)

    @Query("SELECT * FROM photos WHERE status = :status")
    suspend fun listByStatus(status: String): List<PhotoRecord>

    /**
     * For a queued row whose bytes are gone: it can never be sent, and leaving
     * it pending would stall everything behind it.
     */
    @Query("DELETE FROM photos WHERE mediaId = :id")
    suspend fun delete(id: Long)

    /** Only the album queue: a hand-picked file was asked for once and still counts. */
    @Query("DELETE FROM photos WHERE status = 'pending' AND kind = 'photo'")
    suspend fun deletePending()

    @Query("SELECT * FROM photos WHERE status = 'pending' AND kind = 'file'")
    suspend fun listPendingFiles(): List<PhotoRecord>

    /** Drops queued one-shot files/folders without touching album sources or history. */
    @Query("DELETE FROM photos WHERE status = 'pending' AND kind = 'file'")
    suspend fun deletePendingFiles(): Int
}
