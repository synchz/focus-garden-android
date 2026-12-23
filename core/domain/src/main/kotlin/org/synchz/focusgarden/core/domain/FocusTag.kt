package org.synchz.focusgarden.core.domain

/**
 * An optional label the user picks before starting a session, so History can be filtered by kind
 * of work. A tag is only a label: it never changes timing, completion or credit.
 *
 * [GENERAL] is the default. Every session stored before tags existed (database version 2 and
 * earlier) reads back as [GENERAL], and so does any stored tag this version does not know.
 */
enum class FocusTag {
    GENERAL,
    DEEP_WORK,
    STUDY,
    READING,
    CREATIVE;

    companion object {
        /** The tag of a session that was started without choosing one. */
        val DEFAULT: FocusTag = GENERAL
    }
}
