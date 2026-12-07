package org.synchz.focusgarden.core.domain

/**
 * The readings stored when a session row was last written.
 *
 * @property elapsedRealtimeMillis Reading of [Clock.elapsedRealtimeMillis] at the last start or
 * resume of the session.
 * @property bootId Reading of [BootIdentity.currentBootId] when the row was last written, or null
 * if the device did not report one.
 */
data class ResumeAnchor(
    val elapsedRealtimeMillis: Long,
    val bootId: Long?,
)

/** Why a stored session could not be brought back. */
enum class InterruptionReason {
    /** The boot count changed: the device restarted. */
    BOOT_CHANGED,

    /** The stored or the current boot count is unknown, so the same boot cannot be confirmed. */
    BOOT_UNCONFIRMED,

    /** The monotonic clock reads lower than the stored reading, so it must have restarted. */
    CLOCK_BEHIND_STORED,

    /** The stored row could not be read by this version. */
    UNREADABLE_SESSION,
}

/** The outcome of [RestoreTiming.restore]. */
sealed interface RestoreResult {
    /** The session continues. A running session has its elapsed time banked up to now. */
    data class Restored(val session: ActiveSession) : RestoreResult

    /** The session ended without a completion and without reward. */
    data class Interrupted(val reason: InterruptionReason) : RestoreResult
}

/**
 * How an active session is brought back after the process died. Pure functions: every reading is
 * passed in.
 *
 * The monotonic clock keeps counting across process death but starts again when the device
 * reboots. It is used only when the same boot is confirmed: both boot counts are known and equal,
 * and the monotonic reading did not go down. In every other case (boot count changed, either
 * value unknown, or a lower reading) there is no trustworthy measure of the time that passed, so
 * the session is interrupted. The wall clock is never used: it can be set by the user, so it
 * cannot measure focus time. An unknown boot count is treated like a reboot even if the uptime
 * looks higher, because a reboot cannot be ruled out.
 */
object RestoreTiming {

    /** True when the monotonic clock is still the one the [stored] reading came from. */
    fun isConfirmedSameBoot(stored: ResumeAnchor, nowElapsedMillis: Long, nowBootId: Long?): Boolean {
        val storedBootId = stored.bootId ?: return false
        if (nowBootId == null || storedBootId != nowBootId) return false
        return nowElapsedMillis >= stored.elapsedRealtimeMillis
    }

    /** Why the same boot is not confirmed, or null when it is. */
    fun interruptionReason(
        stored: ResumeAnchor,
        nowElapsedMillis: Long,
        nowBootId: Long?,
    ): InterruptionReason? {
        val storedBootId = stored.bootId
        return when {
            storedBootId == null || nowBootId == null -> InterruptionReason.BOOT_UNCONFIRMED
            storedBootId != nowBootId -> InterruptionReason.BOOT_CHANGED
            nowElapsedMillis < stored.elapsedRealtimeMillis -> InterruptionReason.CLOCK_BEHIND_STORED
            else -> null
        }
    }

    /**
     * The session as it stands now, or an interruption. A paused session gains nothing while the
     * process was dead. A running session banks the time since [stored] (capped at its planned
     * length) and restarts counting at [nowElapsedMillis], so [FocusRules] needs no change.
     */
    fun restore(
        session: ActiveSession,
        stored: ResumeAnchor,
        nowElapsedMillis: Long,
        nowBootId: Long?,
    ): RestoreResult {
        interruptionReason(stored, nowElapsedMillis, nowBootId)?.let {
            return RestoreResult.Interrupted(it)
        }
        if (session.status != SessionStatus.RUNNING) return RestoreResult.Restored(session)
        val banked = session.accumulatedElapsedMillis + (nowElapsedMillis - stored.elapsedRealtimeMillis)
        return RestoreResult.Restored(
            session.copy(
                accumulatedElapsedMillis = banked.coerceAtMost(session.plannedMillis),
                lastResumeMillis = nowElapsedMillis,
            ),
        )
    }
}
