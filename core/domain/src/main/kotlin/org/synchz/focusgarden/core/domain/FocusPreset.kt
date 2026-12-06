package org.synchz.focusgarden.core.domain

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** The session lengths a user can choose from. */
enum class FocusPreset(val minutes: Int) {
    MINUTES_1(1),
    MINUTES_15(15),
    MINUTES_25(25),
    MINUTES_50(50);

    /** The planned length of a session started with this preset. */
    val duration: Duration get() = minutes.minutes
}
