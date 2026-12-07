package org.synchz.focusgarden.core.data.room

import androidx.room.Entity
import androidx.room.PrimaryKey
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.ResumeAnchor
import org.synchz.focusgarden.core.domain.SessionStatus

/**
 * The one running or paused session. The table never holds more than one row: the primary key is
 * the constant [SLOT], so an insert replaces the previous row.
 *
 * The three `lastResume` columns are the clock readings taken when the session last started or
 * resumed. They let a restarted process work out how much running time has passed, see
 * [org.synchz.focusgarden.core.domain.RestoreTiming].
 */
@Entity(tableName = "active_session")
internal data class ActiveSessionEntity(
    @PrimaryKey val slot: Int = SLOT,
    val sessionId: Long,
    val preset: String,
    val status: String,
    val accumulatedElapsedMillis: Long,
    val lastResumeElapsedRealtimeMillis: Long,
    val lastResumeWallClockMillis: Long,
    /** Boot identity at the last resume, or null when the device did not report one. */
    val lastResumeBootId: Long?,
) {
    fun toDomain(): ActiveSession = ActiveSession(
        id = sessionId,
        preset = FocusPreset.valueOf(preset),
        status = SessionStatus.valueOf(status),
        accumulatedElapsedMillis = accumulatedElapsedMillis,
        lastResumeMillis = lastResumeElapsedRealtimeMillis,
    )

    fun anchor(): ResumeAnchor = ResumeAnchor(
        elapsedRealtimeMillis = lastResumeElapsedRealtimeMillis,
        wallClockMillis = lastResumeWallClockMillis,
        bootId = lastResumeBootId,
    )

    companion object {
        const val SLOT = 1

        fun from(session: ActiveSession, wallClockMillis: Long, bootId: Long?) = ActiveSessionEntity(
            sessionId = session.id,
            preset = session.preset.name,
            status = session.status.name,
            accumulatedElapsedMillis = session.accumulatedElapsedMillis,
            lastResumeElapsedRealtimeMillis = session.lastResumeMillis,
            lastResumeWallClockMillis = wallClockMillis,
            lastResumeBootId = bootId,
        )
    }
}
