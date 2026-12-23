package org.synchz.focusgarden.core.data.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.DateTimeException
import java.time.LocalDate
import org.synchz.focusgarden.core.domain.CompletedSession

/**
 * A session that ran to its full length. The primary key is the session id, so the database itself
 * refuses a second record for the same session.
 *
 * The last four columns are null only for a row migrated from database version 1, which was
 * recorded before history fields existed. A row written by this version has all of them.
 *
 * @property preset Stable preset code, see [StoredCodes].
 * @property recordedLocalDate ISO date (yyyy-MM-dd) computed once when the row was written, in the
 * zone [recordedZoneId]. Never recomputed.
 * @property tag Stable tag code, see [StoredCodes.tagCode]. A row from before version 3 gets
 * [StoredCodes.TAG_GENERAL] from the column default. An unknown code reads as
 * [org.synchz.focusgarden.core.domain.FocusTag.GENERAL]: it does not make the row unreadable.
 */
@Entity(tableName = "completed_session")
internal data class CompletedSessionEntity(
    @PrimaryKey val sessionId: Long,
    val preset: Int,
    val plannedMillis: Long,
    val focusedMillis: Long,
    val startedAtEpochMillis: Long?,
    val recordedAtEpochMillis: Long?,
    val recordedLocalDate: String?,
    val recordedZoneId: String?,
    @ColumnInfo(defaultValue = "1") val tag: Int = StoredCodes.TAG_GENERAL,
) {
    /**
     * The record, or null when this version cannot read the row (unknown preset code, an
     * impossible length, no positive focused time, or a date that is not ISO). The row stays in
     * the database and is counted as unreadable, so the screens can say so instead of dropping it
     * silently. A completed session always has positive focused time, which is also the rule of
     * the Garden and History derivations.
     */
    fun toDomainOrNull(): CompletedSession? {
        val presetValue = StoredCodes.presetOrNull(preset) ?: return null
        if (sessionId <= 0L || plannedMillis <= 0L || focusedMillis <= 0L) return null
        val date = try {
            recordedLocalDate?.let { LocalDate.parse(it) }
        } catch (e: DateTimeException) {
            return null
        }
        return CompletedSession(
            id = sessionId,
            preset = presetValue,
            focusedMillis = focusedMillis,
            plannedMillis = plannedMillis,
            startedAtEpochMillis = startedAtEpochMillis,
            recordedAtEpochMillis = recordedAtEpochMillis,
            recordedLocalDate = date,
            recordedZoneId = recordedZoneId,
            tag = StoredCodes.tagOf(tag),
        )
    }

    companion object {
        fun from(record: CompletedSession) = CompletedSessionEntity(
            sessionId = record.id,
            preset = StoredCodes.presetCode(record.preset),
            plannedMillis = record.plannedMillis,
            focusedMillis = record.focusedMillis,
            startedAtEpochMillis = record.startedAtEpochMillis,
            recordedAtEpochMillis = record.recordedAtEpochMillis,
            recordedLocalDate = record.recordedLocalDate?.toString(),
            recordedZoneId = record.recordedZoneId,
            tag = StoredCodes.tagCode(record.tag),
        )
    }
}
