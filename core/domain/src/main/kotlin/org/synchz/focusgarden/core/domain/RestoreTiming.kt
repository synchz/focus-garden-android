package org.synchz.focusgarden.core.domain

/**
 * The clock readings stored when a running session last started or resumed.
 *
 * @property elapsedRealtimeMillis Reading of [Clock.elapsedRealtimeMillis] at that moment.
 * @property wallClockMillis Reading of [WallClock.currentTimeMillis] at that moment.
 * @property bootId Reading of [BootIdentity.currentBootId] at that moment, or null if unknown.
 */
data class ResumeAnchor(
    val elapsedRealtimeMillis: Long,
    val wallClockMillis: Long,
    val bootId: Long?,
)

/**
 * How a running session is brought back after the process died. Pure functions: every reading is
 * passed in.
 *
 * The monotonic clock keeps counting across process death, so the time that passed is the
 * difference between two of its readings. It starts again from zero when the device reboots. After
 * a reboot the only available estimate is the wall clock difference, which is wrong if the user
 * changed the time in between. That estimate is clamped to zero so a clock set backwards never
 * gives a session negative or extra time.
 *
 * A reboot is detected by a changed [BootIdentity] value. When either value is unknown, a monotonic
 * reading that is lower than the stored one is taken as a reboot. A reboot that cannot be detected
 * by either test (unknown boot id, and the device has since run longer than before) is treated as
 * no reboot, which can give a different, wrong amount of time.
 */
object RestoreTiming {

    /** True when the monotonic clock is still the one the [stored] reading came from. */
    fun isSameBoot(stored: ResumeAnchor, nowElapsedMillis: Long, nowBootId: Long?): Boolean {
        val storedBootId = stored.bootId
        return if (storedBootId != null && nowBootId != null) {
            storedBootId == nowBootId
        } else {
            nowElapsedMillis >= stored.elapsedRealtimeMillis
        }
    }

    /** Milliseconds of running time that passed since [stored], never negative. */
    fun runningMillisSince(
        stored: ResumeAnchor,
        nowElapsedMillis: Long,
        nowWallMillis: Long,
        nowBootId: Long?,
    ): Long {
        val delta = if (isSameBoot(stored, nowElapsedMillis, nowBootId)) {
            nowElapsedMillis - stored.elapsedRealtimeMillis
        } else {
            nowWallMillis - stored.wallClockMillis
        }
        return delta.coerceAtLeast(0L)
    }

    /**
     * The session as it stands now. A paused session gains nothing while the process was dead and
     * is returned unchanged. A running session banks the time since [stored] (capped at its planned
     * length) and restarts counting at [nowElapsedMillis], so [FocusRules] needs no change.
     */
    fun restore(
        session: ActiveSession,
        stored: ResumeAnchor,
        nowElapsedMillis: Long,
        nowWallMillis: Long,
        nowBootId: Long?,
    ): ActiveSession {
        if (session.status != SessionStatus.RUNNING) return session
        val banked = session.accumulatedElapsedMillis +
            runningMillisSince(stored, nowElapsedMillis, nowWallMillis, nowBootId)
        return session.copy(
            accumulatedElapsedMillis = banked.coerceAtMost(session.plannedMillis),
            lastResumeMillis = nowElapsedMillis,
        )
    }
}
