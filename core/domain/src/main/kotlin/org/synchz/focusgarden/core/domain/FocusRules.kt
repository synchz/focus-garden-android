package org.synchz.focusgarden.core.domain

import java.time.Instant
import java.time.ZoneId

/**
 * The session state machine as pure functions. Nothing here reads a clock: callers pass in a
 * reading of [Clock.elapsedRealtimeMillis], so every transition can be tested with a fake clock.
 * Wall clock readings are passed in too, and are only copied into history fields.
 *
 * Transitions that are not allowed return null and leave the input unchanged.
 */
object FocusRules {

    /**
     * A new running session that starts counting at [nowMillis]. [startedAtEpochMillis] is the wall
     * clock reading at this first start. It labels history and never affects the countdown, and
     * neither does [tag].
     */
    fun start(
        id: Long,
        preset: FocusPreset,
        nowMillis: Long,
        startedAtEpochMillis: Long? = null,
        tag: FocusTag = FocusTag.DEFAULT,
    ): ActiveSession = ActiveSession(
        id = id,
        preset = preset,
        status = SessionStatus.RUNNING,
        accumulatedElapsedMillis = 0L,
        lastResumeMillis = nowMillis,
        startedAtEpochMillis = startedAtEpochMillis,
        tag = tag,
    )

    /**
     * Banks the time since the last resume and stops the countdown.
     *
     * Precondition: [nowMillis] is before the deadline. At or after the deadline the session is
     * complete, so this returns null and the caller must complete the session instead. Also null
     * unless the session is running.
     */
    fun pause(session: ActiveSession, nowMillis: Long): ActiveSession? {
        if (session.status != SessionStatus.RUNNING) return null
        if (isExpired(session, nowMillis)) return null
        return session.copy(
            status = SessionStatus.PAUSED,
            accumulatedElapsedMillis = elapsedMillis(session, nowMillis),
        )
    }

    /**
     * Restarts the countdown from [nowMillis]. Null unless paused. Also null for a paused session
     * that has no time left, which [pause] never produces: such a session must be completed.
     */
    fun resume(session: ActiveSession, nowMillis: Long): ActiveSession? {
        if (session.status != SessionStatus.PAUSED) return null
        if (isExpired(session, nowMillis)) return null
        return session.copy(status = SessionStatus.RUNNING, lastResumeMillis = nowMillis)
    }

    /** Focused time so far, from the clock reading and never from counting ticks. */
    fun elapsedMillis(session: ActiveSession, nowMillis: Long): Long {
        val running = when (session.status) {
            SessionStatus.RUNNING -> (nowMillis - session.lastResumeMillis).coerceAtLeast(0L)
            SessionStatus.PAUSED -> 0L
        }
        return (session.accumulatedElapsedMillis + running).coerceAtMost(session.plannedMillis)
    }

    /** Time left, never negative. A paused session keeps the same value at every reading. */
    fun remainingMillis(session: ActiveSession, nowMillis: Long): Long =
        session.plannedMillis - elapsedMillis(session, nowMillis)

    /** True when the full planned length has been focused. A paused session never expires. */
    fun isExpired(session: ActiveSession, nowMillis: Long): Boolean =
        remainingMillis(session, nowMillis) <= 0L

    /**
     * The completion record for [session], or null while it still has time left. The record is
     * stamped with [recordedAtEpochMillis] and with the local date of that instant in [zone],
     * computed here once, and carries the session's tag. [nowMillis] decides only whether the
     * session is complete.
     */
    fun complete(
        session: ActiveSession,
        nowMillis: Long,
        recordedAtEpochMillis: Long,
        zone: ZoneId,
    ): CompletedSession? {
        if (!isExpired(session, nowMillis)) return null
        return CompletedSession(
            id = session.id,
            preset = session.preset,
            focusedMillis = session.plannedMillis,
            plannedMillis = session.plannedMillis,
            startedAtEpochMillis = session.startedAtEpochMillis,
            recordedAtEpochMillis = recordedAtEpochMillis,
            recordedLocalDate = Instant.ofEpochMilli(recordedAtEpochMillis).atZone(zone).toLocalDate(),
            recordedZoneId = zone.id,
            tag = session.tag,
        )
    }
}
