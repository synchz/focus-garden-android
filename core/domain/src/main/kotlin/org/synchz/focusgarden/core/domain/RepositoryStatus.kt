package org.synchz.focusgarden.core.domain

/** What went wrong in a repository operation. Never carries a stack trace or user data. */
data class RepositoryError(
    val message: String?,
    /** True when trying again can help. Every persistence error is treated as retryable. */
    val retryable: Boolean = true,
)

/** Whether the repository has read its stored data. */
sealed interface RepositoryStatus {
    /** The first load has not finished. [FocusRepositoryState] holds no real data yet. */
    data object Loading : RepositoryStatus

    /** The data is loaded and operations work. */
    data object Ready : RepositoryStatus

    /**
     * The load failed. The state holds no data from storage (it is not an empty Ready state).
     * [FocusSessionRepository.retry] loads again.
     */
    data class Failed(val error: RepositoryError) : RepositoryStatus
}

/** The outcome of a repository call that can fail in storage. */
sealed interface RepositoryResult<out T> {
    /** The call ran. [value] says what it did, which can be a rejection such as a stale id. */
    data class Success<out T>(val value: T) : RepositoryResult<T>

    /** Storage failed. The last committed state is unchanged, and the call can be repeated. */
    data class Failed(val error: RepositoryError) : RepositoryResult<Nothing>
}

/** The value of a successful result, or null after a failure. */
fun <T> RepositoryResult<T>.getOrNull(): T? = (this as? RepositoryResult.Success)?.value
