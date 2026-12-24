package org.synchz.focusgarden

import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.Timeout
import org.synchz.focusgarden.core.data.FocusRepositoryFactory
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.RepositoryResult
import org.synchz.focusgarden.core.domain.RepositoryStatus
import org.synchz.focusgarden.core.domain.testing.FakeBootIdentity
import org.synchz.focusgarden.core.domain.testing.FakeClock
import org.synchz.focusgarden.core.domain.testing.FakeFocusPreferencesRepository
import org.synchz.focusgarden.core.domain.testing.FakeWallClock
import org.synchz.focusgarden.core.domain.testing.FakeZoneProvider
import org.synchz.focusgarden.core.domain.testing.MINUTE
import org.synchz.focusgarden.feature.focus.FocusPreferencesViewModel
import org.synchz.focusgarden.feature.focus.FocusRoute
import org.synchz.focusgarden.feature.focus.FocusSemanticsKeys
import org.synchz.focusgarden.feature.focus.FocusSessionTicker
import org.synchz.focusgarden.feature.focus.FocusTestTags
import org.synchz.focusgarden.feature.focus.FocusViewModel
import org.synchz.focusgarden.feature.garden.GardenRoute
import org.synchz.focusgarden.feature.garden.GardenTestTags
import org.synchz.focusgarden.feature.garden.GardenViewModel
import org.synchz.focusgarden.feature.history.HistoryRoute
import org.synchz.focusgarden.feature.history.HistoryTestTags
import org.synchz.focusgarden.feature.history.HistoryViewModel
import org.synchz.focusgarden.ui.navigation.AppTestTags
import org.synchz.focusgarden.ui.navigation.FocusGardenNavHost
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

/**
 * Demo screenshots for the README and PR reviews (FG-13). Not a visual regression test: nothing is
 * compared with a reference image.
 *
 * The real navigation host, routes and ViewModels run on an in-memory Room repository seeded through
 * the repository contract with fake clocks, so every date, duration, plant and remaining time is
 * fixed. The screens are drawn in a fixed 400 x 800 dp frame at font scale 1, in light and in dark,
 * and each capture is taken only after its state is asserted through semantics.
 *
 * It writes `focus-idle`, `focus-running`, `garden` and `history`, each `-light.png` and `-dark.png`,
 * to [OUTPUT_DIR] under the app's external files directory, where `capture-demo-screenshots.sh`
 * pulls them. It runs only when the instrumentation argument `fgScreenshots` is `true`, so the
 * regular `connectedDebugAndroidTest` run (which uninstalls the app and would delete the files)
 * skips it. It needs the animator duration scale at 0 (the CI emulator's `disable-animations`), so
 * the Focus ring and the routes take their reduced motion path and nothing is mid animation.
 */
class DemoScreenshotTest {

    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(Timeout.seconds(180)).around(composeRule)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val zone: ZoneId = ZoneOffset.UTC
    private val today: LocalDate = LocalDate.of(2026, 12, 21)
    private val clock = FakeClock()
    private val wallClock = FakeWallClock(at(today, 7))
    private val zones = FakeZoneProvider(zone)
    private val repository: FocusSessionRepository = FocusRepositoryFactory.createInMemory(
        context = instrumentation.targetContext,
        clock = clock,
        wallClock = wallClock,
        bootIdentity = FakeBootIdentity(),
        zoneProvider = zones,
        ioDispatcher = Dispatchers.IO,
    )
    private val store = ViewModelStore()
    private var expectedSurface = 0

    @Before
    fun requireCaptureRun() {
        assumeTrue(
            "demo screenshots run only with -e $ARGUMENT true",
            InstrumentationRegistry.getArguments().getString(ARGUMENT) == "true",
        )
        val scale = Settings.Global.getFloat(
            instrumentation.targetContext.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        assertEquals("animator_duration_scale must be 0 for deterministic captures", 0f, scale, 0f)
        // Dates, times and plurals are formatted for the device locale; the expected texts are en-US.
        assertEquals("device locale must be en-US for deterministic captures", Locale.US, Locale.getDefault())
    }

    @After
    fun tearDown() {
        store.clear()
    }

    @Test
    fun captureLight() = captureAll(darkTheme = false)

    @Test
    fun captureDark() = captureAll(darkTheme = true)

    private fun captureAll(darkTheme: Boolean) {
        val theme = if (darkTheme) "dark" else "light"
        seedDemoSessions()
        showApp(darkTheme)

        // Focus, idle: the seeded sessions are all acknowledged, so no completion is replayed.
        awaitStartEnabled()
        composeRule.onNodeWithTag(AppTestTags.NAV_FOCUS).assertIsSelected()
        awaitText(FocusTestTags.REMAINING, "25:00")
        listOf(
            FocusTestTags.LOADING, FocusTestTags.ERROR, FocusTestTags.PAUSE,
            FocusTestTags.COMPLETED_MESSAGE, FocusTestTags.INTERRUPTED_NOTICE,
        ).forEach { composeRule.onNodeWithTag(it).assertDoesNotExist() }
        capture("focus-idle-$theme")

        // Garden: one plant per seeded session.
        composeRule.onNodeWithTag(AppTestTags.NAV_GARDEN).performClick()
        awaitTag(GardenTestTags.GRID)
        composeRule.onNodeWithTag(AppTestTags.NAV_GARDEN).assertIsSelected()
        composeRule.onNodeWithTag(GardenTestTags.LIFETIME_COUNT)
            .assertTextEquals("$DEMO_SESSION_COUNT plants grown")
        listOf(
            GardenTestTags.LOADING, GardenTestTags.ERROR, GardenTestTags.EMPTY,
            GardenTestTags.OLDER_HIDDEN, GardenTestTags.UNREADABLE_NOTICE,
        ).forEach { composeRule.onNodeWithTag(it).assertDoesNotExist() }
        capture("garden-$theme")

        // History: the seven-day chart and lifetime totals at the top of the list.
        composeRule.onNodeWithTag(AppTestTags.NAV_HISTORY).performClick()
        awaitTag(HistoryTestTags.CHART)
        composeRule.onNodeWithTag(AppTestTags.NAV_HISTORY).assertIsSelected()
        composeRule.onNodeWithTag(HistoryTestTags.LIFETIME_COUNT).assertTextEquals("$DEMO_SESSION_COUNT")
        composeRule.onNodeWithTag(HistoryTestTags.LIFETIME_DURATION).assertTextEquals(DEMO_LIFETIME_TEXT)
        composeRule.onNodeWithTag(HistoryTestTags.CHART_SUMMARY).assertTextEquals(DEMO_WEEK_SUMMARY)
        composeRule.onNodeWithTag(HistoryTestTags.CHART).assertIsDisplayed()
        listOf(
            HistoryTestTags.LOADING, HistoryTestTags.ERROR, HistoryTestTags.EMPTY,
            HistoryTestTags.UNREADABLE_NOTICE, HistoryTestTags.UNKNOWN_DATE_NOTICE,
        ).forEach { composeRule.onNodeWithTag(it).assertDoesNotExist() }
        capture("history-$theme")

        // Focus, running: a 25 minute session with 7:18 elapsed on the fake monotonic clock.
        composeRule.onNodeWithTag(AppTestTags.NAV_FOCUS).performClick()
        awaitStartEnabled()
        composeRule.onNodeWithTag(FocusTestTags.preset(FocusPreset.MINUTES_25)).performClick()
        composeRule.onNodeWithTag(FocusTestTags.START).performClick()
        awaitTag(FocusTestTags.PAUSE)
        clock.now += 7 * MINUTE + 18_000L
        awaitText(FocusTestTags.REMAINING, "17:42")
        composeRule.onNodeWithTag(FocusTestTags.SESSION_STATUS).assertTextEquals("Session running")
        // 438 s of 1500 s. Reduced motion draws the exact value, not the next tick's.
        composeRule.onNodeWithTag(FocusTestTags.RING).assert(ringProgress(438f / 1500f))
        assertEquals("a capture recorded a session", DEMO_SESSION_COUNT, repository.state.value.completedSessions.size)
        capture("focus-running-$theme")
    }

    private fun at(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    /** Completes [DEMO_SESSIONS] through the repository, oldest first, each acknowledged. */
    private fun seedDemoSessions() = runBlocking {
        withTimeout(TIMEOUT_MILLIS) { repository.state.first { it.status == RepositoryStatus.Ready } }
        DEMO_SESSIONS.forEach { (daysAgo, hour, preset) ->
            val date = today.minusDays(daysAgo.toLong())
            wallClock.now = at(date, hour)
            val started = (repository.startSession(preset) as RepositoryResult.Success).value
            clock.now += preset.minutes * MINUTE
            wallClock.now = at(date, hour, preset.minutes)
            val record = (repository.completeIfExpired() as RepositoryResult.Success).value
            checkNotNull(record) { "demo session ${started.id} did not complete" }
            repository.acknowledgeCompletion(record.id)
        }
        // "Now" is today at noon, after the last seeded session.
        wallClock.now = at(today, 12)
        assertEquals(DEMO_SESSION_COUNT, repository.state.value.completedSessions.size)
    }

    private fun showApp(darkTheme: Boolean) {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
                FocusViewModel::class.java -> FocusViewModel(repository, clock)
                // FG-11: FocusRoute also needs the preferences ViewModel. Notifications stay off.
                FocusPreferencesViewModel::class.java -> FocusPreferencesViewModel(FakeFocusPreferencesRepository())
                GardenViewModel::class.java -> GardenViewModel(repository, SavedStateHandle())
                HistoryViewModel::class.java -> HistoryViewModel(repository, wallClock, zones, SavedStateHandle())
                else -> error("unexpected $modelClass")
            } as T
        }
        val provider = ViewModelProvider(store, factory)
        val focus = provider[FocusViewModel::class.java]
        val preferences = provider[FocusPreferencesViewModel::class.java]
        val garden = provider[GardenViewModel::class.java]
        val history = provider[HistoryViewModel::class.java]
        composeRule.setContent {
            val base = LocalDensity.current
            // Font scale 1 whatever the device setting, so text metrics are the same on every run.
            CompositionLocalProvider(LocalDensity provides Density(base.density, 1f)) {
                FocusGardenTheme(darkTheme = darkTheme) {
                    expectedSurface = MaterialTheme.colorScheme.surface.toArgb()
                    Box(
                        Modifier
                            .size(FRAME_WIDTH_DP.dp, FRAME_HEIGHT_DP.dp)
                            .background(MaterialTheme.colorScheme.background)
                            // The frame is not a window: no status, navigation bar or cutout padding.
                            .consumeWindowInsets(WindowInsets.safeDrawing)
                            .testTag(FRAME),
                    ) {
                        FocusGardenNavHost(
                            focus = { FocusRoute(viewModel = focus, preferencesViewModel = preferences) },
                            garden = { GardenRoute(onStartFocusing = it, viewModel = garden) },
                            history = { HistoryRoute(onStartFocusing = it, viewModel = history) },
                            sessionTicker = { FocusSessionTicker(viewModel = focus) },
                        )
                    }
                }
            }
        }
    }

    /** Lets every press ripple and tab indicator settle, then writes the frame as `<name>.png`. */
    private fun capture(name: String) {
        composeRule.mainClock.advanceTimeBy(SETTLE_MILLIS)
        composeRule.waitForIdle()
        val bitmap = composeRule.onNodeWithTag(FRAME).captureToImage().asAndroidBitmap()
        val density = instrumentation.targetContext.resources.displayMetrics.density
        // A frame clipped by a small window would give a smaller, misleading image.
        assertEquals("$name width", (FRAME_WIDTH_DP * density).roundToInt().toFloat(), bitmap.width.toFloat(), 1f)
        assertEquals("$name height", (FRAME_HEIGHT_DP * density).roundToInt().toFloat(), bitmap.height.toFloat(), 1f)
        // The corner shows the scheme's surface, so a wrong theme fails here. Surface equals background
        // in both schemes, so this does not prove the screen drew: the semantics checks above do.
        assertEquals("$name top-left pixel", expectedSurface, bitmap.getPixel(0, 0))
        val dir = File(checkNotNull(instrumentation.targetContext.getExternalFilesDir(null)), OUTPUT_DIR)
        check(dir.isDirectory || dir.mkdirs()) { "cannot create $dir" }
        File(dir, "$name.png").outputStream().use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG encoding failed for $name" }
        }
    }

    private fun ringProgress(expected: Float) = SemanticsMatcher("ring progress $expected") { node ->
        val actual = node.config.getOrNull(FocusSemanticsKeys.RingProgress) ?: return@SemanticsMatcher false
        kotlin.math.abs(actual - expected) < 0.001f
    }

    private fun awaitTag(tag: String) = composeRule.waitUntil(TIMEOUT_MILLIS) {
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    private fun awaitText(tag: String, text: String) = composeRule.waitUntil(TIMEOUT_MILLIS) {
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().any { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
        }
    }

    private fun awaitStartEnabled() = composeRule.waitUntil(TIMEOUT_MILLIS) {
        composeRule.onAllNodes(hasTestTag(FocusTestTags.START) and isEnabled())
            .fetchSemanticsNodes().isNotEmpty()
    }

    private companion object {
        const val ARGUMENT = "fgScreenshots"
        const val OUTPUT_DIR = "fg-screenshots"
        const val FRAME = "demo_screenshot_frame"
        const val FRAME_WIDTH_DP = 400
        const val FRAME_HEIGHT_DP = 800
        const val SETTLE_MILLIS = 2_000L
        const val TIMEOUT_MILLIS = 10_000L

        /** (days before today, hour of the start, preset): ten days of realistic use, oldest first. */
        val DEMO_SESSIONS: List<Triple<Int, Int, FocusPreset>> = listOf(
            Triple(9, 9, FocusPreset.MINUTES_25),
            Triple(8, 14, FocusPreset.MINUTES_50),
            Triple(6, 8, FocusPreset.MINUTES_25),
            Triple(6, 16, FocusPreset.MINUTES_15),
            Triple(5, 10, FocusPreset.MINUTES_50),
            Triple(4, 9, FocusPreset.MINUTES_25),
            Triple(4, 11, FocusPreset.MINUTES_25),
            Triple(3, 19, FocusPreset.MINUTES_15),
            Triple(2, 9, FocusPreset.MINUTES_50),
            Triple(2, 15, FocusPreset.MINUTES_25),
            Triple(1, 8, FocusPreset.MINUTES_25),
            Triple(1, 13, FocusPreset.MINUTES_50),
            Triple(1, 20, FocusPreset.MINUTES_15),
            Triple(0, 9, FocusPreset.MINUTES_25),
            Triple(0, 10, FocusPreset.MINUTES_50),
        )
        val DEMO_SESSION_COUNT = DEMO_SESSIONS.size

        /** 7 x 25 + 5 x 50 + 3 x 15 = 470 minutes. */
        const val DEMO_LIFETIME_TEXT = "7 h 50 min"

        /** The last seven days (0 to 6 days ago) hold 13 sessions, 395 minutes. */
        const val DEMO_WEEK_SUMMARY = "6 h 35 min of focus in the last 7 days, 13 sessions."
    }
}
