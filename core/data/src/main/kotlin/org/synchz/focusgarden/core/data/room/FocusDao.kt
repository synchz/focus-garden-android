package org.synchz.focusgarden.core.data.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Plain reads and writes. Combining them into one atomic step is the job of the repository, which
 * runs them inside a single database transaction.
 */
@Dao
internal interface FocusDao {

    @Query("SELECT * FROM active_session WHERE slot = 1")
    suspend fun activeSession(): ActiveSessionEntity?

    /** Replaces the row, if any: there is only one active session. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putActiveSession(entity: ActiveSessionEntity)

    @Query("DELETE FROM active_session")
    suspend fun clearActiveSession()

    /** Returns the new row id, or -1 when a record for that session already exists. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCompleted(entity: CompletedSessionEntity): Long

    @Query("SELECT * FROM completed_session ORDER BY sessionId ASC")
    suspend fun completedSessions(): List<CompletedSessionEntity>

    @Query("SELECT * FROM repository_meta WHERE slot = 1")
    suspend fun meta(): RepositoryMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMeta(entity: RepositoryMetaEntity)
}
