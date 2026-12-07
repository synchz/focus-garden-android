package org.synchz.focusgarden.core.data.room

import androidx.room.Entity
import androidx.room.PrimaryKey
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset

/**
 * A session that ran to its full length. The primary key is the session id, so the database itself
 * refuses a second record for the same session.
 */
@Entity(tableName = "completed_session")
internal data class CompletedSessionEntity(
    @PrimaryKey val sessionId: Long,
    val preset: String,
    val focusedMillis: Long,
) {
    fun toDomain(): CompletedSession = CompletedSession(
        id = sessionId,
        preset = FocusPreset.valueOf(preset),
        focusedMillis = focusedMillis,
    )

    companion object {
        fun from(record: CompletedSession) = CompletedSessionEntity(
            sessionId = record.id,
            preset = record.preset.name,
            focusedMillis = record.focusedMillis,
        )
    }
}
