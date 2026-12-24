# 001 Architecture decision

Status: Accepted for scaffolding

This decision was produced with the `android-agent-toolkit:android-select-architecture` skill and reviewed by the `android-agent-toolkit:android-architect` agent, both from android-agent-toolkit at commit 527d975.

## Context

Focus Garden is an offline-first Android app built with Kotlin and Jetpack Compose.

- Application ID: `org.synchz.focusgarden`. Minimum SDK 26. Compile and target SDK 36.
- Three planned features: focus timer, virtual garden, session history and progress.
- Maintained by one developer at first.
- The app is a public demonstration of android-agent-toolkit, so module boundaries must be enforced by the compiler, not only by convention, and each check must be reproducible.
- The Focus feature first ran on an in-memory repository. Room persistence and process death recovery arrived in FG-03 (see "Persistence and process death" below).
- The Garden feature and the pure Garden and History rules arrived in FG-05 (see "Garden and History rules" below).
- The History feature and the three tab bottom navigation arrived in FG-06 (see "History screen and navigation" below).
- Session tags, streaks, History filters and the shared summary arrived in FG-09 with schema version 3 (see "Tags, streaks, filters and summary" below). No module and no cross-module dependency was added.

At the start of this change the repository held a README and no build files, no earlier architecture records and no other decisions to preserve.

## Decision

Use a layered multi-module structure: `:app`, one module per feature (`:feature:focus`, since FG-05 `:feature:garden` and since FG-06 `:feature:history`), `:core:domain` and `:core:data`. This is the reference variant with `:core:designsystem` deferred. It started with four modules; `:feature:garden` and `:feature:history` were each added under rule 5 below without changing any other boundary.

### Module graph

| Module | Plugins | Responsibility | May depend on |
|---|---|---|---|
| `:app` | Android application, Kotlin Android, Compose compiler, Hilt, KSP | Application class, single activity, adaptive navigation bar or rail (`ui/navigation`), Compose theme (`ui/theme`), Hilt module that binds implementations to contracts, backup and offline manifest policy | `:feature:focus`, `:feature:garden`, `:feature:history`, `:core:domain`, `:core:data` |
| `:feature:focus` | Android library, Kotlin Android, Compose compiler, Hilt, KSP | Focus screen, state holder (`@HiltViewModel`), UI state | `:core:domain` |
| `:feature:garden` | Android library, Kotlin Android, Compose compiler, Hilt, KSP | Garden screen, state holder (`@HiltViewModel`), UI state, plant drawings | `:core:domain` |
| `:feature:history` | Android library, Kotlin Android, Compose compiler, Hilt, KSP | History screen (seven day chart, lifetime totals, completed sessions), state holder (`@HiltViewModel`), UI state | `:core:domain` |
| `:core:domain` | Kotlin JVM | Models, repository contract, clock abstractions (`Clock`, `WallClock`, `BootIdentity`), pure session rules and restore timing, pure Garden and History derivations (`PlantStage`, `GardenRules`, `HistoryRules`) | no project module |
| `:core:data` | Android library, Kotlin Android, KSP, Room plugin | Room database, internal `RoomFocusRepository`, public `FocusRepositoryFactory` (`create` for the app, `createInMemory` for instrumented tests in other modules), in-memory reference repository, JVM clock | `:core:domain` |

```
:app --> :feature:focus ----> :core:domain
 |                               ^  ^  ^
 +-----> :feature:garden --------+  |  |
 +-----> :feature:history ----------+  |
 +--------> :core:data ----------------+
 +-------------------------------------> :core:domain
```

### Dependency rules

1. `:core:domain` applies only the Kotlin JVM plugin and has no `project(...)` dependency. Android, AndroidX, Compose, Hilt and persistence types cannot be imported there, so a violation is a compile error.
2. A feature module (`:feature:focus`, `:feature:garden`, `:feature:history`) depends on `:core:domain` only: never on `:core:data`, `:app` or another feature. It sees domain contracts only. A feature that needs to lead to another one exposes an event (for example `GardenRoute(onStartFocusing = ...)` and `HistoryRoute(onStartFocusing = ...)`) and `:app` wires it.
3. `:core:data` has `:core:domain` as its only project dependency. It is an Android library with Room and KSP, and has no Hilt dependency. Room is an `implementation` dependency and its types are `internal`, so no other module can compile against Room. `RoomFocusRepository` is `internal`, and `:app` gets a `FocusSessionRepository` only through the public `FocusRepositoryFactory.create(...)`, which returns the domain contract. Hilt is not used in `:core:data`.
4. Only `:app` sees both contracts and implementations. All bindings live in `:app` (`di/DataModule.kt`).
5. A new feature module (`:feature:garden` in FG-05, `:feature:history` in FG-06) follows rule 2 and is joined to the others only in `:app`. It is added to `feature_modules` in `.github/scripts/check-architecture.sh` in the same change, which then holds it to every feature rule; until then the check fails on the unknown module.
6. Feature modules and `:core:domain` never reference `androidx.room`, in build files or sources. `.github/scripts/check-architecture.sh` fails if they do, and also if `:app` references Room (see "Checks that show the structure holds" for the full list it enforces).

### Choices recorded

- Dependency injection: Hilt. Bindings use `@Provides` in `:app` because the implementations carry no annotations. `:core:data` has no Hilt dependency. The domain module carries no DI annotations. The ViewModel is annotated in `:feature:focus`, which is why that module applies Hilt and KSP.
- Data source: `RoomFocusRepository`, created through `FocusRepositoryFactory` and bound in `:app` as a singleton with the Android clocks, boot identity and zone provider. It is stored in `focus-garden.db`. `InMemoryFocusSessionRepository` stays in `:core:data` as the fast reference implementation, with its unit tests. It is not bound in the app.
- Time: `Clock` in domain exposes monotonic elapsed milliseconds. `ElapsedRealtimeClock` in `:app` implements it with `SystemClock.elapsedRealtime()`, which keeps counting while the device sleeps. `NanoTimeClock` in data (`System.nanoTime()`) stays as a plain JVM implementation, but it is not bound in the app because it stops in deep sleep on Android. `WallClock` (`System.currentTimeMillis()`), `BootIdentity` (`Settings.Global.BOOT_COUNT`) and `ZoneProvider` (`java.time.ZoneId`) are domain interfaces with Android implementations in `:app`. The wall clock and zone are used only to attribute history. `BootIdentity` is used only to confirm a restart is in the same boot.
- Use cases: none yet. The only operations are plain repository calls, and a use case that forwards one call would add nothing. The session state machine is a set of pure functions, `FocusRules`, in `:core:domain`, and the repository applies them atomically, so no use case is needed for it. A use case is added when a rule appears that spans more than one repository.
- Theme: `FocusGardenTheme` lives in `:app/ui/theme` (`Color.kt`, `Type.kt`, `Shape.kt`, `Theme.kt`): full Material 3 light and dark schemes, a defined type scale and shapes, no dynamic color so the colors are the same on every device. `:feature:focus` reads `MaterialTheme` roles only (colors, typography, shapes). It never imports from `:app`. A small internal `FocusSpacing` object in `:feature:focus` holds spacing and size steps, because the feature cannot see the theme module. The window background in `res/values*/colors.xml` duplicates the Compose background so the launch window matches the first frame, and a unit test keeps the two equal.
- `:core:designsystem` stays deferred (FG-04, revisited in FG-05). The theme is consumed by one feature through `MaterialTheme` and the spacing object is used by one feature, so a module would be a placeholder with no second consumer. The trigger is unchanged: add the module when a second feature needs shared UI, and then move the spacing object and any shared components there, updating this record first. FG-05: `:feature:garden` is the second feature. What it shares with Focus is small and has no shared component yet: the spacing steps (`GardenSpacing` repeats the `FocusSpacing` values) and the 20-line reduced motion reader. Both are repeated in the feature, marked as such in their source, so this step adds no module. The trigger is now close: the bottom navigation (Epic 4) or the History screen, whichever first shares a component, creates `:core:designsystem` and moves both helpers there. FG-06: neither shares a component. The History screen draws its own chart and rows, and the navigation bar lives in `:app`, which already owns the theme. History repeats the same two helpers a third time (`HistorySpacing`, and `ReducedMotion.kt` in the Garden pattern), marked as such in their source, so this step still adds no module. Three copies of the same two helpers is the limit: the next change that touches any of them, or the first composable shared by two features, creates `:core:designsystem` and moves all three copies there, updating this record first.
- Reduced motion (FG-04): `FocusScreen`, `TimerRing` and the completion animation take a stateless `reduceMotion: Boolean`. Only `FocusRoute`, the stateful entry, derives it from `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` and refreshes it when the screen resumes. With it set nothing animates: the ring shows each tick as a step and the completion shows a finished state.
- Animation rules (FG-04): the ring moves linearly between ticks toward the value expected at the next tick while counting down (asserted by unit and Compose tests, not visually reviewed), and snaps without animation when the session changes. Pausing can step the ring back by less than one tick. The sprout animation is covered by tests and a CI recording, not visually reviewed. The completion animation plays at most once per completion id. The last celebrated id is saved with `rememberSaveable`, and the animation plays only when the screen watched a session run in the same composition, so rotation, recreation and process restore never replay it. This is state of the animation only. It reads no clock and changes nothing in the domain or the data layer, so it stays in the composition and not in the ViewModel. The only ViewModel change is that `FocusUiState` carries `completionId`.
- Test only API (FG-04): `FocusSemanticsKeys` in `:feature:focus` is public so Compose tests in `:app` can read the ring progress and the celebration growth. They are not read by accessibility services. The Compose tests of the Focus screen live in `:app/src/androidTest` because CI already runs that module on the emulator and `:app` owns the real theme. When a second feature arrives they should move next to their feature.
- Build files repeat `compileSdk`, `minSdk` and the JVM target 17 across the three Android and JVM module groups. Convention plugins are deferred until the duplication costs more than it clarifies.

## Garden and History rules

Added by FG-05. Plants and history are derived, never stored.

- No plants table and no schema change in FG-05: Room stayed at version 2 with its migration from 1 (FG-09 later moved it to version 3 for the session tag, still without a plants table). Every plant is computed from a `CompletedSession`, so the garden cannot drift from the history, and nothing needs migrating.
- `PlantStage` (`:core:domain`): the stage depends only on the focused time. Under 15 minutes is a seed, under 25 a sprout, under 50 a sapling, 50 or more a mature tree, so the four presets map one to one onto the four stages.
- `GardenRules` (`:core:domain`, pure): one plant per completed session id (deduplicated, and a record without positive focused time grows nothing). The active, paused, cancelled and interrupted sessions have no completion record, so they grow nothing. Appearance (variant and a small horizontal offset) comes from the session id alone through a fixed SplitMix64 mixer, with pinned values in a unit test, so recreation, process restart and an app update draw the same garden. No `Random`, no clock. At most 28 plants are shown, newest recorded first (record time descending, undated legacy records last, session id breaking ties), with the lifetime count and the number hidden. `unreadableCompletedCount` is carried through and grows no plant.
- `HistoryRules` (`:core:domain`, pure): seven consecutive local dates ending with today, built with `LocalDate.minusDays`, so a daylight saving day never skips or repeats a date. A session belongs to its stored `recordedLocalDate`, never recomputed from the epoch time. Days without completions are zero. Legacy records without a date count in the lifetime totals, are flagged with an unknown date and are left out of the chart. The caller passes today's date, so the rules read no clock. The History screen (FG-06) consumes it.
- `:feature:garden`: `GardenViewModel` maps `FocusSessionRepository.state` through `GardenUiState.from` on every snapshot, so a completion anywhere shows at once. Loading and Failed are separate states and never shown as an empty garden. Retry calls `FocusSessionRepository.retry()`. On returning to the foreground it calls `completeIfExpired()` (idempotent in the repository) so a session that ended in the background grows its plant. The screen is stateless (`GardenScreen(state, onStartFocusing, onRetry, reduceMotion)`); the plant sway is decorative, off with reduced motion, and its angle is read only in the draw phase.
- Navigation: shown by the bottom navigation since FG-06 (see "History screen and navigation").
- Offline and backup: the app requests no network permission. Its only runtime permission is `POST_NOTIFICATIONS` (FG-11), asked for only when the user turns the completion notification on, on Android 13 and later; a denial falls back to in-app feedback. `android:allowBackup="false"` stays, and `android:dataExtractionRules` (API 31+, cloud backup and device transfer) and `android:fullBackupContent` (API 26 to 30) exclude the database and every other domain, because `allowBackup="false"` alone does not stop a device-to-device transfer on API 31 and later. `OfflinePolicyTest` in `:app` checks the manifests of every module and both rule files.

## History screen and navigation

Added by FG-06 (Epics 3 and 4). No schema change: Room stays at version 2, and History, like the Garden, is derived from `CompletedSession` records.

- `:feature:history`: `HistoryViewModel` depends on `FocusSessionRepository`, `WallClock` and `ZoneProvider` (all domain contracts, bound in `:app`). It combines the repository snapshot with a calendar reading (today's local date and the zone) through the pure `HistoryUiState.from`, which calls `HistoryRules.derive`. Loading, Failed (with Retry when retryable), `Ready.Empty` (zero totals, seven zero bars, Start focusing) and `Ready.Populated` are separate states; loading and failure are never shown as empty. The screen is read only: no control changes a session.
- Calendar refresh: the calendar is read when the state is first collected, again just after the next local midnight (computed with `LocalDate.atStartOfDay(zone)`, so DST is handled) and at most every 60 seconds, so a changed clock or zone is noticed without help. It is also read at once on `ON_RESUME` and on the `ACTION_DATE_CHANGED`, `ACTION_TIME_CHANGED` and `ACTION_TIMEZONE_CHANGED` broadcasts (a non-exported receiver registered only while the screen is shown). The wall clock only chooses the chart window; it never changes a record or a duration, and records are never regrouped.
- Recorded time: a row shows its stored `recordedLocalDate` and the time of `recordedAtEpochMillis` in the stored `recordedZoneId` (now carried by `HistoryEntry`), so date and time always agree. Only a missing or unknown zone id falls back to the current zone, for the time alone. A legacy record without a date shows "Unknown date" and no time, keeps its lifetime credit and is in no bar. Unreadable rows give a notice and count in no total.
- Navigation: `FocusGardenNavHost` in `:app` (`ui/navigation`) shows a Material 3 `NavigationBar` with Focus, Garden and History. It is a saved enum plus a `rememberSaveableStateHolder`, not navigation-compose: three flat top level tabs need no back stack, arguments or deep links, so the library would add a dependency and per-entry ViewModel stores without a job. Each route calls `hiltViewModel()` with the activity as the owner, so switching tabs never recreates the Focus ViewModel or its ticker, and the session itself lives in the singleton repository, so a tab switch cannot cancel, reset or duplicate it. Back on Garden or History returns to Focus. Garden and History's Start focusing events select Focus. navigation-compose is added when a destination needs arguments or a back stack.
- Adaptive navigation (FG-10): the same host shows the `NavigationBar` below 600 dp of shell width and a `NavigationRail` at the start edge from 600 dp (`TopLevelNavigationLayout.forWidth`, the Material 3 compact to medium breakpoint, measured with `BoxWithConstraints` on the full window shell, never by device type). It stays in `:app` `ui/navigation` with a hand-built bar and rail instead of `NavigationSuiteScaffold`: no new dependency, the rule is a pure function with JVM tests, and the bar and rail keep the `nav_bar`, `nav_rail` and item tags the gate scripts use. No module or dependency changes. The content keeps its composition position when the chrome switches, so a resize across the breakpoint keeps the shown screen and its saved state. Insets: the chrome pads the system bars and the display cutout on its own edge, the content area consumes that side, and each screen keeps its `safeDrawingPadding` for the others. Foldable posture (`FoldingFeature`) is not handled: no screen has content that a hinge would split badly; revisit with a list-detail or two pane layout.
- Tests: `HistoryViewModelTest` (JVM, fake repository, fake wall clock and zone on virtual time). In `:app/src/androidTest`: `BottomNavigationTest` on the real app, `SeededNavigationTest` on an in-memory Room repository from `FocusRepositoryFactory.createInMemory` seeded through the contract with fake clocks, and `HistoryScreenTest` on fake states. The emulator gate runs on API 26, 34 and 36, and its flow script checks the tabs and the lifetime counts after the reboot stage.

## Tags, streaks, filters and summary

Added by FG-09. Advice from the `android-architect`, `room-migration-planner` and `unit-test-writer` agents was followed except where noted in `docs/verification/FG-09-history-tags-streaks-room-v3.md`.

- `FocusTag` (`:core:domain`): `GENERAL` (the default), `DEEP_WORK`, `STUDY`, `READING`, `CREATIVE`. `ActiveSession.tag` and `CompletedSession.tag` default to `GENERAL`; `FocusRules.complete` copies the tag into the record. `FocusSessionRepository.startSession(preset, tag = FocusTag.DEFAULT)` keeps every existing caller compiling. A tag is a label only: it never changes timing, completion or credit.
- Schema version 3: `MIGRATION_2_3` (`Migrations.kt`, `internal`) adds `tag INTEGER NOT NULL DEFAULT 1` to `active_session` and `completed_session` with `ALTER TABLE`, so no row is rewritten and the slot triggers stay. Code 1 is `GENERAL`, so every earlier row reads as General. `StoredCodes` assigns 1 to 5; an unknown tag code reads as `GENERAL` and does not make a row unreadable, because unlike a preset a tag affects no credit. `3.json` is exported by the build and committed next to `1.json` and `2.json`.
- Streaks (`HistoryRules.streaks`, `FocusStreaks`): a focus day has at least one valid completion by its stored `recordedLocalDate`. The current streak ends today, or yesterday while today has no completion yet; the best streak is the longest run. Undated legacy rows and rows dated after today are not counted, so a clock change cannot add a streak day.
- Filters (`HistoryDateWindow`, `HistoryFilter`): 7 days, 30 days or all, by stored date and with `minusDays`; an undated row is only in All. A tag filter, or none. Filters apply to the History list and the share summary only; the all-time totals, the streaks and the seven day chart stay unfiltered. `HistoryViewModel` keeps the filter in its `SavedStateHandle`.
- Summary: `HistorySummary` (`:core:domain`, pure) is built from a `HistorySnapshot` and the filter, capped at 50 session lines, with ISO dates. Its words come from `HistorySummaryLabels`; the History screen implements them with its string resources so the text can be translated, and `HistorySummaryLabels.English` is the fallback and test reference. The History route hands the text to `Intent.ACTION_SEND` (`text/plain`) through `Intent.createChooser`. No permission, no file, no `FileProvider`, no network.
- `:core:designsystem` stays deferred. The tag chips reuse `PresetChip` inside `:feature:focus`, the History filter chips are History's own, and neither `FocusSpacing`, `GardenSpacing`, `HistorySpacing` nor the reduced motion readers changed, so the trigger in "Choices recorded" did not fire. The five tag labels are string resources in both `:feature:focus` and `:feature:history`; strings are not the shared helpers that rule counts.

## Variant selected and why

Four modules, from the three-feature plan and the requirement to show compiler-enforced boundaries. A single module cannot enforce anything. Three modules (`:app`, `:domain`, `:data`) enforce a pure domain but put all features in one UI module, so Garden and History would force a later split out of `:app`.

The project plan listed five initial modules. The skill and the architect agent both recommended deferring `:core:designsystem`, and that recommendation was accepted. It has no second consumer yet, so creating it now would add a placeholder module with no job. It is added when a second feature needs shared UI components.

## Rejected alternatives

| Alternative | Reason rejected |
|---|---|
| Single module with layered packages | Boundaries held by convention only. Does not meet the compiler-enforced goal |
| Three modules (`:app`, `:domain`, `:data`) | All features share one UI module, so a second feature forces a restructure. A reasonable fallback if four modules prove too heavy |
| Five modules including `:core:designsystem` now | Empty placeholder with no consumer |
| Hilt bindings in `:core:data` | Would pull Hilt and KSP into a module that needs neither while the data source is in memory |
| Per-feature domain modules | No size or ownership pressure with one developer |
| Use case per repository call | Forwarding calls hides no rule |

## Persistence and process death

Added by FG-03 and revised in its second round. Advice from the `android-architect` agent was followed except where noted in `docs/verification/FG-03-room-persistence.md`.

- Tables (schema version 3 since FG-09, exported to `core/data/schemas` and committed, with `1.json`, `2.json` and `3.json`): `active_session` (one row), `completed_session` (primary key = session id, inserted with IGNORE, so a session has at most one record) and `repository_meta` (one row: highest session id ever issued, last acknowledged completion id, and the pending interruption notice). There is no destructive migration fallback.
- Version 2 fields: `active_session` gains `startedAtEpochMillis` and loses the wall clock reading. `completed_session` gains `plannedMillis`, `startedAtEpochMillis`, `recordedAtEpochMillis`, `recordedLocalDate` (ISO text) and `recordedZoneId`. `repository_meta` gains `interruptedSessionId` and `interruptedPreset`. A completion stores the local date once, at record time, so a later zone change does not move it.
- `Migration(1, 2)` is plain SQL (`Migrations.kt`) and does not depend on the current entity classes. It rebuilds the two session tables, maps enum names to stable codes, copies `focusedMillis` into `plannedMillis`, and leaves the new history fields null for old rows, meaning "recorded before history fields existed". `MigrationTest` opens the exported `1.json` and `2.json` schemas and checks the migrated data.
- Stable stored codes (`StoredCodes`): presets are stored as their minutes (1, 15, 25, 50) and statuses as 1 (running) and 2 (paused). 0 marks an unknown value. Renaming or reordering an enum no longer changes stored data. An unreadable completed row stays in the table and is counted in `unreadableCompletedCount`. An unreadable active row is cleared and replaced by an interruption notice. Neither stops the app from starting.
- Singleton rows: the `slot` column has no default value, and database triggers reject any slot other than 1 on insert and update, for fresh and migrated databases. Room has no annotation for a CHECK constraint, and triggers leave the exported schema as Room generates it.
- Session ids come from the persisted counter in `repository_meta`, not from the highest stored id, because a cancelled session leaves no row and its id must not be reused after a restart.
- Atomicity: every operation holds one mutex, reads the clock once, runs its writes in one Room transaction and publishes one `FocusRepositoryState` after the commit. `state` is a state flow owned by the repository, not a Room query flow, which could show one table before the other. Once an operation holds the lock it runs in `NonCancellable`, so a cancelled caller cannot leave the published state behind the database. Each clock is read once per operation, before the transaction opens. `completeIfExpired` is called every second by the screen, so it touches the database only when a session has actually expired.
- Persistence errors are results, not exceptions. Every mutating call returns `RepositoryResult<T>`: `Success(value)` or `Failed(RepositoryError)`. The pause, resume and cancel success value is still `SessionMutationResult`, so there are three outcomes: applied, rejected (stale session or not allowed) and failed. Only cancellation is rethrown. A failed write leaves the committed snapshot as it was.
- First load: the repository publishes `status` Loading until the stored state is read, then Ready. A failed first load publishes Failed, never an empty Ready state, and every operation and `retry()` retries an unfinished load. The screen shows Loading, then either the stored state or an Error state with Retry, so there is no Idle flash before a restored session.
- Restore rule (`RestoreTiming`, pure, in `:core:domain`): the monotonic clock counts time only within a confirmed same boot, meaning the stored and current boot counts are both known and equal and the current reading is not lower than the stored one. In every other case (a reboot, an unknown stored or current boot count, a lower reading) a running or paused session is interrupted: no completion is recorded, no focus time is credited, and the session id and preset go into a one time notice that the screen shows until it is dismissed. The wall clock never adds focus time. It is used only to attribute history (start time, record time, local date). A paused session gains nothing while the process was dead. In a confirmed same boot the elapsed time is banked into `accumulatedElapsedMillis` (capped at the planned length) and counting restarts at the current reading, so a second restart does not count the same time twice. An expired session is not completed by the load. The first `completeIfExpired` or other operation completes it, exactly once, and a session reconciled after the process was dead is stamped with the wall clock at reconciliation.
- Consequence: on a device where the boot count is unreadable, every process death with an active session ends that session as interrupted. This is accepted, because crediting time that cannot be confirmed would be worse.
- Completion notification (FG-11, opt-in): while the user has turned it on and a session is running, `:app` keeps one inexact `setAndAllowWhileIdle` alarm on the elapsed realtime clock at the session's deadline (`CompletionAlarmCoordinator`, `CompletionAlarmPlanner`). The alarm survives process death, not a reboot (which interrupts the session anyway). Its non-exported receiver calls `completeIfExpired` (so the record is stamped near the deadline rather than when the app is next opened) and `CompletionNotifier` posts at most once per completion id, only while no activity is started. In Doze it can be some minutes late; the credit never depends on it. No foreground service and no exact alarm permission. Exception to "storage lives in `:core:data`": the notifier's ledger (the highest completion id already handled, one long in a private SharedPreferences file excluded from backup) lives in `:app` with the notification code, because it is notification state, not session data, and no other module reads it. The user's preferences themselves are in `:core:data` (`FocusPreferencesFactory`). Completions the screen's ticker records in the same process while the app is hidden are dispatched by the coordinator too; a completion already stored when the process starts is left to the alarm path, so opening the app never notifies an old completion.
- Not covered: a foreground service (a session whose process was killed alerts the user only if the completion notification is on), a real reboot test, and a physical device run.

## Version baseline

All versions are declared in `gradle/libs.versions.toml`. Existence of each artifact was checked on 2026-12-06 and 2026-12-07 with HTTP requests to Maven Central, Google Maven and services.gradle.org. Compatibility notes come from the published Android Gradle plugin 8.11 release notes and artifact metadata. The versions were then built in CI.

| Item | Version | Notes |
|---|---|---|
| JDK | 17 | Android Gradle plugin 8.11 minimum and default. CI uses Temurin 17 |
| Compile SDK, target SDK, minimum SDK | 36, 36, 26 | AGP 8.11 supports up to API 36 |
| Gradle | 8.13 | AGP 8.11 minimum. Wrapper jar and distribution checksums are pinned (see below) |
| Android Gradle plugin | 8.11.1 | |
| Kotlin and Compose compiler plugin | 2.2.21 | The Compose compiler plugin version equals the Kotlin version |
| KSP | 2.2.21-2.0.5 | The 2.0.x suffix is the KSP2 line |
| Compose BOM | 2025.11.01 | Material 3 (1.4.0 in this BOM) is taken from the BOM |
| activity-compose | 1.12.4 | core-ktx 1.17.0 was verified to exist and is pulled in by activity-compose, so it is not declared separately |
| Lifecycle | 2.10.0 | `lifecycle-runtime-compose`, `lifecycle-viewmodel-compose` |
| Hilt | 2.57.2 | Release notes state Kotlin 2.2 support. The compiler depends on the KSP2 line of the symbol-processing API |
| androidx hilt-navigation-compose | 1.3.0 | Used for `hiltViewModel()` through its non-deprecated package |
| kotlinx-coroutines | 1.10.2 | |
| JUnit | 4.13.2 | |
| androidx test runner, ext junit | 1.7.0, 1.3.0 | Used by the instrumented tests in `:app` |
| Room (runtime, ktx, compiler, testing) and the Room Gradle plugin `androidx.room` | 2.8.5 | Added in FG-03. 2.8.5 is the latest stable release in `maven-metadata.xml` on Google Maven (checked 2026-12-07); all four artifacts and the plugin marker exist there. Its POM depends on `kotlin-stdlib` 2.1.20 and coroutines 1.8.1, which Kotlin 2.2.21 and coroutines 1.10.2 satisfy. Room 2.8 generates through KSP2, the line used here (2.2.21-2.0.5). CI built and ran it (see `docs/verification/FG-03-room-persistence.md`) |
| androidx test core | 1.7.0 | Added in FG-03, for `ApplicationProvider` in the Room instrumented tests |
| navigation-compose 2.9.8 | not in the catalog | Verified to exist. FG-06 added three top level destinations without it (see "History screen and navigation"). Added by the first destination that needs arguments or a back stack |

Wrapper checksums (from services.gradle.org):

- `gradle-wrapper.jar` SHA-256: `81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f`
- `gradle-8.13-bin.zip` SHA-256 (set as `distributionSha256Sum`): `20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78`

CI builds and runs this combination (Hilt 2.57.2 and Room 2.8.5 under KSP 2.2.21-2.0.5). The results are in the verification records.

## Consequences

- Sessions and history survive process death within the same boot. The in-memory repository was replaced by Room by changing the binding in `:app` and the data module. `:feature:focus` did not change its dependencies or its module boundaries, but its sources did change: the `FocusScreen` test tag semantics in round 1, and in round 2 the Loading state, the Error state with Retry, operation error text, and the interruption notice with its Dismiss button.
- `:core:data` is now an Android library with KSP. It has no `test` task. Its database tests are instrumented tests that need the emulator, and the shared repository contract tests (in `:core:domain` test fixtures) run against both repositories.
- Six modules (four before FG-05, five before FG-06) means six build files and some repeated configuration, accepted for the enforced boundaries.
- The Focus screen drives the timer engine: start, pause, resume, cancel (after a confirmation) and completion, on the Room repository. If a session expires while the app is in the background, its completion is reconciled when the app returns to the foreground, if it has not already been recorded.
- Checks in this repository show that boundaries are declared and compile. They do not show the design is right for the product.

## Deferred

`:core:designsystem` (trigger close, see "Choices recorded"), navigation-compose, use cases, convention plugins. The launcher icon was added in FG-04. The Garden feature and the History rules were added in FG-05. The History screen and the bottom navigation were added in FG-06. Tags, streaks, filters, the share summary and schema version 3 were added in FG-09.

## Open questions and assumptions

| Question | Assumption used |
|---|---|
| Is there a minimum session length or a completed versus abandoned rule? | Not yet specified. No use case now |
| Sync or backend? | None. Offline only |
| Starting a session while one is active | The repository returns the active session unchanged, and the screen disables the Start button |
| Timer transition rules | Accepted. Natural expiry credits a session with one completion. Cancel returns to Idle without credit, unless the deadline was already reached, in which case the session is completed and credited instead. Pause, resume and cancel carry the expected session id, checked in the same atomic step as the change, so a request for an earlier session cannot change a later one. Completion acknowledgement is owned by the repository and stored in the database, so neither recreating the screen nor restarting the process replays a completion |

The scaffold branch was merged into the FG-02 branch. The emulator job runs the instrumented tests there: a launch smoke test, a cancel confirmation test and a rotation test. Their results are recorded in the FG-02 verification record after the first CI run.

## Checks that show the structure holds

| Rule | How to check |
|---|---|
| Domain is Android-free | `core/domain/build.gradle.kts` applies only the Kotlin JVM plugin. `./gradlew :core:domain:dependencies --configuration compileClasspath` lists no `androidx`, `com.android` or persistence artifacts |
| Features see domain only | The only `project(...)` in `feature/focus/build.gradle.kts`, `feature/garden/build.gradle.kts` and `feature/history/build.gradle.kts` is `:core:domain`, and their resolved compile classpaths hold no other project module |
| Data depends only on domain | Its only `project(...)` dependency is `:core:domain` |
| Wiring works | `./gradlew :app:assembleDebug` succeeds and the app launches to the Focus screen |
| Room stays in `:core:data` | `.github/scripts/check-architecture.sh` fails if a feature module or `:core:domain` references `androidx.room`, if `:app` declares or imports it, if a feature or the `:app` compile classpath holds it, if `:core:data` exposes it with `api(...)`, or if a declaration in its `room` package is not `internal` |
| The check itself works | `.github/scripts/test-check-architecture.sh` plants violations and expects the check to fail on each |
| Tests | `./gradlew :core:domain:test testDebugUnitTest` for JVM tests (including the contrast, window color and Focus helper tests in `:app` and `:feature:focus`), `./gradlew connectedDebugAndroidTest` for the `:app` and Room tests on an emulator |
| Theme tokens only in the feature | `feature/focus`, `feature/garden` and `feature/history` have no import from `org.synchz.focusgarden.ui.theme` and no `project(":app")`. Convention, plus the architecture check for the dependency |
| No plants table | Room schema version stays 2 and `core/data/schemas` gains no file. Plants come from `GardenRules`, history from `HistoryRules` |
| Schema is committed | CI step "Check exported Room schema is committed" fails when the exported schema is missing, changed or not committed |

What `check-architecture.sh` enforces automatically: the module dependency rules (domain has no project or Android, AndroidX, Hilt, Dagger or KSP dependency, data depends only on domain, each feature in `feature_modules` depends only on domain, statically and on its resolved classpath, nothing depends on app), Room confined to `:core:data` (sources, build files, compile classpaths, no `api(...)`), `internal` declarations in the Room package, and coverage of every module build file and every module included in `settings.gradle.kts`. Not enforced by it, kept by convention and tests: injected clocks and dispatchers, no wall clock timing, bindings only in `:app` (the script does not check where bindings live), stateless composables, and the use of the factory instead of constructing the repository.
