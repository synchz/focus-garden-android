package org.synchz.focusgarden.core.domain

/**
 * Shared rules for reading completed sessions in Garden and History. Pure: no clock is read.
 *
 * A session counts when its focused time is positive. Records are unique by id in both
 * repositories (the id is the primary key), but the derivations deduplicate again so that a
 * duplicated record can never grow a second plant or count twice.
 */
internal object CompletedSessionOrdering {

    /**
     * Newest recorded first: [CompletedSession.recordedAtEpochMillis] descending, records without
     * one (written before history fields existed) after every dated record, and the session id
     * descending to break ties, so the order never depends on the input order.
     */
    val newestFirst: Comparator<CompletedSession> =
        compareBy<CompletedSession> { it.recordedAtEpochMillis == null }
            .thenByDescending { it.recordedAtEpochMillis ?: Long.MIN_VALUE }
            .thenByDescending { it.id }

    /** The sessions that count, each id once, newest first. */
    fun validNewestFirst(sessions: List<CompletedSession>): List<CompletedSession> =
        sessions
            .filter { it.focusedMillis > 0L }
            .sortedWith(newestFirst)
            .distinctBy { it.id }
}
