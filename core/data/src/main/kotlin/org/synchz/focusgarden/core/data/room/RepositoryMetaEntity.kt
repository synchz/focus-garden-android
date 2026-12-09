package org.synchz.focusgarden.core.data.room

import androidx.room.Entity
import androidx.room.PrimaryKey
import org.synchz.focusgarden.core.domain.InterruptedSession

/**
 * Single row of repository bookkeeping that is not part of a session. Like the active session
 * table it takes slot [SLOT] only (primary key plus database triggers). Build rows with [of].
 *
 * @property lastIssuedSessionId The highest session id ever handed out. Kept here, and not derived
 * from the session tables, because a cancelled session leaves no row and its id must not be reused.
 * @property lastAcknowledgedCompletionId Completions up to this id were already shown to the user.
 * @property interruptedSessionId Id of a session a restart ended, until the user dismisses the
 * notice. Null when there is no notice.
 * @property interruptedPreset Preset code of that session, or null when it could not be read.
 */
@Entity(tableName = "repository_meta")
internal data class RepositoryMetaEntity(
    @PrimaryKey val slot: Int,
    val lastIssuedSessionId: Long,
    val lastAcknowledgedCompletionId: Long,
    val interruptedSessionId: Long?,
    val interruptedPreset: Int?,
) {
    fun interruption(): InterruptedSession? = interruptedSessionId?.let {
        InterruptedSession(it, interruptedPreset?.let(StoredCodes::presetOrNull))
    }

    companion object {
        const val SLOT = 1

        fun of(
            lastIssuedSessionId: Long = 0L,
            lastAcknowledgedCompletionId: Long = 0L,
            interruption: InterruptedSession? = null,
        ) = RepositoryMetaEntity(
            slot = SLOT,
            lastIssuedSessionId = lastIssuedSessionId,
            lastAcknowledgedCompletionId = lastAcknowledgedCompletionId,
            interruptedSessionId = interruption?.sessionId,
            interruptedPreset = interruption?.preset?.let(StoredCodes::presetCode),
        )
    }
}
