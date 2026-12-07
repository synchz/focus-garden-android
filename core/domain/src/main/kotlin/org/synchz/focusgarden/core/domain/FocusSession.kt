package org.synchz.focusgarden.core.domain

/**
 * A focus session that has been started.
 *
 * @property id Identifier that is unique within one repository.
 * @property preset The chosen session length.
 * @property startedAtElapsedMillis Reading of [Clock.elapsedRealtimeMillis] when the session
 * started. It is only meaningful when compared with other readings from the same clock.
 */
data class FocusSession(
    val id: Long,
    val preset: FocusPreset,
    val startedAtElapsedMillis: Long,
)
