package org.synchz.focusgarden.core.data.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import org.synchz.focusgarden.core.domain.ActiveSession
import org.synchz.focusgarden.core.domain.ResumeAnchor

/**
 * The one running or paused session. The table never holds more than one row: the primary key is
 * the constant [SLOT], an insert replaces the previous row, and database triggers (see
 * [FocusDatabase]) reject every other slot value. Build rows with [from], which sets the slot.
 *
 * [lastResumeElapsedRealtimeMillis] and [lastResumeBootId] are the readings taken when the row was
 * written. They let a restarted process confirm the same boot and work out how much running time
 * has passed, see [org.synchz.focusgarden.core.domain.RestoreTiming]. No wall clock reading is
 * stored for timing.
 *
 * @property preset Stable preset code, see [StoredCodes].
 * @property status Stable status code, see [StoredCodes].
 * @property lastResumeBootId Boot identity when the row was written, or null when the device did not
 * report one.
 * @property startedAtEpochMillis Wall clock at the first start. Null for a row migrated from
 * database version 1, which did not store it.
 * @property tag Stable tag code, see [StoredCodes.tagCode]. A row from before version 3 gets
 * [StoredCodes.TAG_GENERAL] from the column default.
 */
@Entity(tableName = "active_session")
internal data class ActiveSessionEntity(
    @PrimaryKey val slot: Int,
    val sessionId: Long,
    val preset: Int,
    val status: Int,
    val accumulatedElapsedMillis: Long,
    val lastResumeElapsedRealtimeMillis: Long,
    val lastResumeBootId: Long?,
    val startedAtEpochMillis: Long?,
    @ColumnInfo(defaultValue = "1") val tag: Int = StoredCodes.TAG_GENERAL,
) {
    /** The session, or null when a code is unknown or a value is impossible for this version. */
    fun toDomainOrNull(): ActiveSession? {
        val presetValue = StoredCodes.presetOrNull(preset) ?: return null
        val statusValue = StoredCodes.statusOrNull(status) ?: return null
        val session = ActiveSession(
            id = sessionId,
            preset = presetValue,
            status = statusValue,
            accumulatedElapsedMillis = accumulatedElapsedMillis,
            lastResumeMillis = lastResumeElapsedRealtimeMillis,
            startedAtEpochMillis = startedAtEpochMillis,
            tag = StoredCodes.tagOf(tag),
        )
        val valid = sessionId > 0L &&
            accumulatedElapsedMillis in 0L..session.plannedMillis &&
            lastResumeElapsedRealtimeMillis >= 0L
        return session.takeIf { valid }
    }

    fun anchor(): ResumeAnchor = ResumeAnchor(
        elapsedRealtimeMillis = lastResumeElapsedRealtimeMillis,
        bootId = lastResumeBootId,
    )

    companion object {
        const val SLOT = 1

        fun from(session: ActiveSession, bootId: Long?) = ActiveSessionEntity(
            slot = SLOT,
            sessionId = session.id,
            preset = StoredCodes.presetCode(session.preset),
            status = StoredCodes.statusCode(session.status),
            accumulatedElapsedMillis = session.accumulatedElapsedMillis,
            lastResumeElapsedRealtimeMillis = session.lastResumeMillis,
            lastResumeBootId = bootId,
            startedAtEpochMillis = session.startedAtEpochMillis,
            tag = StoredCodes.tagCode(session.tag),
        )
    }
}
