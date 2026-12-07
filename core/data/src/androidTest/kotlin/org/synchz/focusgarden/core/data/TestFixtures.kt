package org.synchz.focusgarden.core.data

import android.content.Context
import androidx.room.Room
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.synchz.focusgarden.core.data.room.FocusDao
import org.synchz.focusgarden.core.data.room.FocusDatabase
import org.synchz.focusgarden.core.data.room.ActiveSessionEntity
import org.synchz.focusgarden.core.data.room.CompletedSessionEntity
import org.synchz.focusgarden.core.data.room.RepositoryMetaEntity
import org.synchz.focusgarden.core.domain.BootIdentity
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.WallClock

const val MINUTE = 60_000L

class FakeClock(start: Long = 1_000L) : Clock {
    private val value = AtomicLong(start)
    var now: Long
        get() = value.get()
        set(v) = value.set(v)

    override fun elapsedRealtimeMillis(): Long = value.get()
}

class FakeWallClock(start: Long = 1_700_000_000_000L) : WallClock {
    private val value = AtomicLong(start)
    var now: Long
        get() = value.get()
        set(v) = value.set(v)

    override fun currentTimeMillis(): Long = value.get()
}

class FakeBootIdentity(@Volatile var id: Long? = 1L) : BootIdentity {
    override fun currentBootId(): Long? = id
}

/**
 * A DAO that counts every call and can be told to fail, to prove that a failed transaction leaves
 * nothing behind and that idle polling does not touch the database.
 */
internal class FlakyDao(private val delegate: FocusDao) : FocusDao {
    val calls = AtomicInteger()
    @Volatile var failInsertCompleted = false
    @Volatile var failPutMeta = false

    override suspend fun activeSession(): ActiveSessionEntity? {
        calls.incrementAndGet()
        return delegate.activeSession()
    }

    override suspend fun putActiveSession(entity: ActiveSessionEntity) {
        calls.incrementAndGet()
        delegate.putActiveSession(entity)
    }

    override suspend fun clearActiveSession() {
        calls.incrementAndGet()
        delegate.clearActiveSession()
    }

    override suspend fun insertCompleted(entity: CompletedSessionEntity): Long {
        calls.incrementAndGet()
        if (failInsertCompleted) throw IllegalStateException("insertCompleted failed on purpose")
        return delegate.insertCompleted(entity)
    }

    override suspend fun completedSessions(): List<CompletedSessionEntity> {
        calls.incrementAndGet()
        return delegate.completedSessions()
    }

    override suspend fun meta(): RepositoryMetaEntity? {
        calls.incrementAndGet()
        return delegate.meta()
    }

    override suspend fun putMeta(entity: RepositoryMetaEntity) {
        calls.incrementAndGet()
        if (failPutMeta) throw IllegalStateException("putMeta failed on purpose")
        delegate.putMeta(entity)
    }
}

internal fun inMemoryDatabase(context: Context): FocusDatabase =
    Room.inMemoryDatabaseBuilder(context, FocusDatabase::class.java).build()

internal fun fileDatabase(context: Context, name: String): FocusDatabase =
    Room.databaseBuilder(context, FocusDatabase::class.java, name).build()

internal fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.IO)
