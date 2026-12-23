package org.synchz.focusgarden.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import org.synchz.focusgarden.core.data.FocusPreferencesFactory
import org.synchz.focusgarden.core.data.FocusRepositoryFactory
import org.synchz.focusgarden.core.domain.BootIdentity
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.FocusPreferencesRepository
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.WallClock
import org.synchz.focusgarden.core.domain.ZoneProvider
import org.synchz.focusgarden.time.ElapsedRealtimeClock
import org.synchz.focusgarden.time.SettingsBootIdentity
import org.synchz.focusgarden.time.SystemWallClock
import org.synchz.focusgarden.time.SystemZoneProvider

/**
 * The single place that connects domain contracts to their implementations.
 * The repository is database-backed and comes from the public factory in `:core:data`. Feature code
 * still sees only [FocusSessionRepository]. The Android clocks, boot identity and zone live here.
 * `InMemoryFocusSessionRepository` stays in `:core:data` as the fast reference implementation.
 */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideClock(): Clock = ElapsedRealtimeClock()

    @Provides
    @Singleton
    fun provideWallClock(): WallClock = SystemWallClock()

    @Provides
    @Singleton
    fun provideZoneProvider(): ZoneProvider = SystemZoneProvider()

    @Provides
    @Singleton
    fun provideBootIdentity(@ApplicationContext context: Context): BootIdentity =
        SettingsBootIdentity(context.contentResolver)

    @Provides
    @Singleton
    fun provideFocusSessionRepository(
        @ApplicationContext context: Context,
        clock: Clock,
        wallClock: WallClock,
        bootIdentity: BootIdentity,
        zoneProvider: ZoneProvider,
    ): FocusSessionRepository = FocusRepositoryFactory.create(
        context = context,
        clock = clock,
        wallClock = wallClock,
        bootIdentity = bootIdentity,
        zoneProvider = zoneProvider,
        ioDispatcher = Dispatchers.IO,
    )

    @Provides
    @Singleton
    fun provideFocusPreferencesRepository(@ApplicationContext context: Context): FocusPreferencesRepository =
        FocusPreferencesFactory.create(context = context, ioDispatcher = Dispatchers.IO)
}
