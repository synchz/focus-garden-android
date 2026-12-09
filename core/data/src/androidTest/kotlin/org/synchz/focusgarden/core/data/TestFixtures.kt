package org.synchz.focusgarden.core.data

import android.content.Context
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.synchz.focusgarden.core.data.room.ActiveSessionEntity
import org.synchz.focusgarden.core.data.room.CompletedSessionEntity
import org.synchz.focusgarden.core.data.room.FocusDao
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.data.room.RepositoryMetaEntity
import org.synchz.focusgarden.core.domain.RepositoryResult

/** The value of a successful result. A failure is a test error. */
internal fun <T> RepositoryResult<T>.ok(): T = when (this) {
    is RepositoryResult.Success -> value
    is RepositoryResult.Failed -> throw AssertionError("Expected success but got $error")
}

/**
 * A DAO that counts every call, can be told to fail, and can pause inside a call, to prove that a
 * failed transaction leaves nothing behind, that idle polling does not touch the database, and
 * that cancellation at any point leaves state and database in step.
 *
 * The hooks run inside the call, so they run inside the repository's transaction. A hook that
 * suspends keeps the transaction open until it is released.
 */
internal class FlakyDao(private val delegate: FocusDao) : FocusDao {
    val calls = AtomicInteger()
    @Volatile var failInsertCompleted = false
    @Volatile var failPutMeta = false
    @Volatile var failPutActive = false
    @Volatile var failReads = false
    @Volatile var beforePutActive: (suspend () -> Unit)? = null
    @Volatile var beforeInsertCompleted: (suspend () -> Unit)? = null

    override suspend fun activeSession(): ActiveSessionEntity? {
        calls.incrementAndGet()
        if (failReads) throw IllegalStateException("activeSession failed on purpose")
        return delegate.activeSession()
    }

    override suspend fun putActiveSession(entity: ActiveSessionEntity) {
        calls.incrementAndGet()
        beforePutActive?.invoke()
        if (failPutActive) throw IllegalStateException("putActiveSession failed on purpose")
        delegate.putActiveSession(entity)
    }

    override suspend fun clearActiveSession() {
        calls.incrementAndGet()
        delegate.clearActiveSession()
    }

    override suspend fun insertCompleted(entity: CompletedSessionEntity): Long {
        calls.incrementAndGet()
        beforeInsertCompleted?.invoke()
        if (failInsertCompleted) throw IllegalStateException("insertCompleted failed on purpose")
        return delegate.insertCompleted(entity)
    }

    override suspend fun completedSessions(): List<CompletedSessionEntity> {
        calls.incrementAndGet()
        if (failReads) throw IllegalStateException("completedSessions failed on purpose")
        return delegate.completedSessions()
    }

    override suspend fun meta(): RepositoryMetaEntity? {
        calls.incrementAndGet()
        if (failReads) throw IllegalStateException("meta failed on purpose")
        return delegate.meta()
    }

    override suspend fun putMeta(entity: RepositoryMetaEntity) {
        calls.incrementAndGet()
        if (failPutMeta) throw IllegalStateException("putMeta failed on purpose")
        delegate.putMeta(entity)
    }
}

internal fun inMemoryDatabase(context: Context): FocusDatabase = FocusDatabase.inMemory(context)

internal fun fileDatabase(context: Context, name: String): FocusDatabase =
    FocusDatabase.openFile(context, name)

internal fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.IO)
