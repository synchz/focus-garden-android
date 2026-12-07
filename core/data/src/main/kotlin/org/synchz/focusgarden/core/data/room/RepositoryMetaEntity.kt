package org.synchz.focusgarden.core.data.room

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Single row of repository bookkeeping that is not part of a session.
 *
 * @property lastIssuedSessionId The highest session id ever handed out. Kept here, and not derived
 * from the session tables, because a cancelled session leaves no row and its id must not be reused.
 * @property lastAcknowledgedCompletionId Completions up to this id were already shown to the user.
 */
@Entity(tableName = "repository_meta")
internal data class RepositoryMetaEntity(
    @PrimaryKey val slot: Int = SLOT,
    val lastIssuedSessionId: Long = 0L,
    val lastAcknowledgedCompletionId: Long = 0L,
) {
    companion object {
        const val SLOT = 1
    }
}
