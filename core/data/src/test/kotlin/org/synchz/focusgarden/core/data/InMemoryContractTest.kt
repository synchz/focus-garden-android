package org.synchz.focusgarden.core.data

import org.synchz.focusgarden.core.domain.testing.FakeBootIdentity
import org.synchz.focusgarden.core.domain.testing.FakeClock
import org.synchz.focusgarden.core.domain.testing.FakeWallClock
import org.synchz.focusgarden.core.domain.testing.FakeZoneProvider
import org.synchz.focusgarden.core.domain.testing.FocusRepositoryContractTest
import org.synchz.focusgarden.core.domain.testing.RepositoryHarness

/** Runs the shared repository contract against the in-memory implementation. */
class InMemoryContractTest : FocusRepositoryContractTest() {
    override fun createHarness(): RepositoryHarness {
        val clock = FakeClock()
        val wall = FakeWallClock()
        val zone = FakeZoneProvider()
        val repository = InMemoryFocusSessionRepository(clock, wall, zone)
        return RepositoryHarness(
            repository = repository,
            clock = clock,
            wallClock = wall,
            bootIdentity = FakeBootIdentity(),
            zoneProvider = zone,
            // Memory has nothing to restore from, so a restart is the same repository.
            restartSameBoot = { repository },
            close = {},
        )
    }
}
