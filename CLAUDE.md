# Focus Garden: instructions for Claude Code

## Project summary

Focus Garden is an offline-first Android app (Kotlin, Jetpack Compose) that turns completed focus sessions into a growing virtual garden. It has three screens: Focus (timer), Garden (one plant per completed session) and History (sessions, totals, seven-day chart). There is no network, no backend and no runtime language model.

- Application ID: `org.synchz.focusgarden`
- Min SDK 26, target SDK 36, compile SDK 36, JDK 17

Current status: the four-module structure is in place and the Focus screen works (presets, start, pause, resume, cancel with confirmation, completion once, rotation and landscape layout) on a Room database. FG-04 polished it: light and dark themes, a countdown ring that moves linearly between ticks (asserted by unit and Compose tests, not visually reviewed; pausing can step it back by less than one tick), a reduced motion fallback, a one time completion animation (covered by tests and a CI recording, not visually reviewed), accessibility semantics, layouts meant to hold at 200% font scale and an adaptive launcher icon. Sessions survive process death within the same boot. After a reboot, or when the boot cannot be confirmed, an active session is interrupted with no credit and a one time notice. The screen shows Loading until the stored state is known and an Error state with Retry on storage failures. FG-05 added the pure Garden and History rules in `:core:domain` (`PlantStage`, `GardenRules`, `HistoryRules`) and the `:feature:garden` module (Garden screen and ViewModel). FG-06 added the `:feature:history` module (History screen: seven-day chart, lifetime totals, read-only completed sessions list) and a three tab Material 3 bottom navigation in `:app` (Focus, Garden, History), so all three screens are reachable. FG-07 added an unsigned `release` build type with R8 and resource shrinking, which CI builds, checks (`check-release-apk.sh`) and launches on the API 34 emulator (`release-launch-smoke.sh`) on every PR. FG-08 made each Garden plant tappable: it opens a plant detail (a Material 3 `ModalBottomSheet`, or a `Dialog` with reduced motion) with species, stage, focus time, completion date and "plant N of M". It also added milestone progress (`GardenMilestone`, `GardenMilestones`) and merged, announced Loading and Error states. Its Compose tests in `GardenScreenTest` first ran in CI on head a5defd7 (run 51433537625, API 34): 9 of 86 `:app` instrumented tests failed, from test tags lost under `clearAndSetSemantics` and the Loading spinner's progress semantics not merging. On head 9937a88 (run 51438319995) 1 of 86 failed, from a test assertion defect. After that fix, Android CI run 51444926095 on head d7d0961 passed (API 34): `:app` 86 instrumented tests and `:core:data` 83, with 0 failures, 0 errors and 0 skipped, and the release launch smoke passed. FG-10 made that navigation adaptive: a bar on compact widths and a rail from 600 dp (tablets, unfolded foldables, phones in landscape), with edge-to-edge insets handled by the chrome on its own edge. Its Compose tests (`AdaptiveNavigationTest`) were compiled locally and have not run on an emulator until CI runs them; no tablet, foldable or desktop window run has been done. FG-09 added an optional session tag (`FocusTag`, General by default) chosen on Focus and stored with Room schema version 3, daily streaks, History filters by date window (7D, 30D, All) and tag, and a Share summary button that hands plain text to the system share sheet (no permission, no network). FG-11 added local completion feedback preferences (`FocusPreferences`: completion haptic, on by default, and an opt-in local completion notification) in a sheet opened from the Focus top bar, and the notification itself (channel, Android 13 permission asked only on opt-in, silent fallback to in-app feedback when not allowed). The FG-11 instrumented tests were compiled locally only; no real notification or vibration has been observed. FG-12 hardened accessibility, localization and drawing: abbreviated durations (preset chips, History chart summary and rows) have spoken descriptions, History counts use `NumberFormat` for the locale, plant, ring and sprout drawing caches its `Path` and `Stroke` objects in `drawWithCache`, History bar heights animate in the layout phase, and `lintDebug` reports no issues (no measurement was taken: the performance changes rest on code reading). Not built yet: a signed release, an App Bundle, a Baseline Profile and a Play upload. UI checks run in CI only: Compose tests on the API 34 emulator of `android-ci.yml`, and the emulator gate (`emulator-gate.yml`) on API 26, 34 and 36. The FG-06 and FG-09 instrumented tests were compiled locally and have not run on an emulator until CI runs them. No physical device run, no TalkBack run and no real reboot test have been done. Do not describe those as done.

## Modules

Recorded in `docs/architecture/001-architecture-decision.md`. Read it before adding a module or a cross-module dependency, and update it first when the structure changes.

| Module | Kind | May depend on |
|---|---|---|
| `:app` | Android application (Hilt, KSP) | `:feature:focus`, `:feature:garden`, `:feature:history`, `:core:domain`, `:core:data` |
| `:feature:focus` | Android library (Compose, Hilt, KSP) | `:core:domain` |
| `:feature:garden` | Android library (Compose, Hilt, KSP) | `:core:domain` |
| `:feature:history` | Android library (Compose, Hilt, KSP) | `:core:domain` |
| `:core:domain` | Pure Kotlin JVM | no project module |
| `:core:data` | Android library (Room, KSP, no Hilt) | `:core:domain` |

Rules:

- `:core:domain` has no Android, Compose, Hilt or persistence dependency.
- A feature module depends on `:core:domain` only: never on `:core:data`, `:app` or another feature. Cross-feature navigation is an event that `:app` wires.
- Only `:app` binds contracts to implementations (`di/DataModule.kt`).
- No `:core:designsystem` yet. Garden and History repeat two small helpers from Focus (spacing steps, reduced motion reader); three copies is the limit, so the next change to them or the first shared component creates the module and moves them (see the decision record).
- `RoomFocusRepository` is `internal` to `:core:data`. Other modules get a `FocusSessionRepository` from `FocusRepositoryFactory` (`create` for the app, `createInMemory` for instrumented tests that need their own seeded Room repository).

`.github/scripts/check-architecture.sh` enforces these automatically (it fails closed, and `.github/scripts/test-check-architecture.sh` tests it with planted violations):

- `:core:domain` has no project dependency and no Android, AndroidX, Hilt, Dagger or KSP plugin or library in its build file, and its compile classpath holds none of them.
- `:core:data` depends on no project other than `:core:domain`.
- Each module in `feature_modules` (`:feature:focus`, `:feature:garden`, `:feature:history`) depends on no project other than `:core:domain`, in its build file and on its resolved compile classpath, and nothing depends on `:app`.
- Room stays in `:core:data`: the feature modules and `:core:domain` do not mention `androidx.room`, `:app` declares and imports no Room, the feature and `:app` compile classpaths hold no `androidx.room`, `:core:data` does not expose Room with `api(...)`, and every declaration in its `room` package is `internal`.
- Every module build file and every module included in `settings.gradle.kts` is covered by a rule, so a new module fails the check until the script knows it.

Everything else described here (injected clocks, no wall clock timing, stateless composables, bindings only in `:app`) is a convention kept by code and tests, not by that script.

## Where things live

All paths are under the module's `src/main`.

- State machine: `FocusRules` in `:core:domain`. Pure functions that take a clock reading. Disallowed transitions return null.
- Repository contract: `FocusSessionRepository` in `:core:domain`. Pause, resume and cancel take the expected session id, checked in the same atomic step as the change, and return a `SessionMutationResult`. The repository owns completion acknowledgement (`acknowledgeCompletion`, `FocusRepositoryState.lastAcknowledgedCompletionId`), so a recreated screen does not replay a completion.
- Implementation: `RoomFocusRepository` (internal) in `:core:data`, created through `FocusRepositoryFactory`, which returns `FocusSessionRepository`. `:app` binds it as a singleton with the Android clocks, boot identity and zone provider. It runs each operation under one mutex and one Room transaction and publishes one `FocusRepositoryState` snapshot after the commit. Storage failures come back as `RepositoryResult.Failed`, not as exceptions. `InMemoryFocusSessionRepository` stays in `:core:data` as a reference implementation and is not bound in the app.
- Database: Room schema version 3 with migrations 1 to 2 and 2 to 3 (`MIGRATION_2_3` adds `tag INTEGER NOT NULL DEFAULT 1` to both session tables). Schema JSON files (`1.json`, `2.json`, `3.json`) are committed under `core/data/schemas` and CI checks them. Change the database only together with the new schema file.
- Restore after process death: `RestoreTiming` in `:core:domain`. The monotonic clock is used only when the boot is confirmed to be the same. After a reboot, or when the boot cannot be confirmed, the session is interrupted with no credit. The wall clock never adds focus time; it is used only to attribute history.
- History: a completed session stores its start time, record time and the local date at record time.
- Garden milestones and plant detail: `GardenMilestone` (First Sprout 1, Budding Patch 5, Thriving Grove 10, Full Bed 28), `GardenMilestones.progress` (`MilestoneProgress`) by lifetime plant count, and `PlantDetails.detailFor` (`PlantDetail`, `PlantSpecies` from the variant) in `:core:domain`. A plant's number counts from the oldest plant (1) and includes hidden older plants. Pure; nothing stored.
- Garden and History rules: `PlantStage`, `GardenRules` (`GardenPlant`, `GardenSnapshot`) and `HistoryRules` (`DailyFocusBucket`, `HistoryEntry`, `HistorySnapshot`) in `:core:domain`. Pure, derived from `CompletedSession` records: there is no plants table, and no schema version adds one. Plant appearance comes from the session id only. At most 28 plants are shown. History attributes a session to its stored `recordedLocalDate` and takes today's date as a parameter.
- Tags, streaks, filters, summary (FG-09): `FocusTag` (`GENERAL` default; on `ActiveSession` and `CompletedSession`; `startSession(preset, tag = FocusTag.DEFAULT)`), `HistoryRules.streaks` and `FocusStreaks`, `HistoryDateWindow` and `HistoryFilter`, `HistorySummary` and `HistorySummaryLabels` in `:core:domain`. Tag codes 1 to 5 in `StoredCodes`; an unknown code reads as General. Filters limit the History list and the summary only, never the totals, streaks or chart.
- Garden UI: `GardenRoute`, `GardenScreen`, `GardenUiState` (Loading, Failed, Ready.Empty, Ready.Populated with `selectedPlant` and `milestones`), `GardenViewModel`, `PlantArt`, `PlantDetailSheet` (and the public stateless `PlantDetailContent`), `MilestoneCard`, `GardenSpacing`, `GardenTestTags` in `:feature:garden`. The open plant detail is the session id in the ViewModel's `SavedStateHandle`, so it survives rotation and process death; `onPlantSelected` and `onDetailDismissed` change it. Unit tests: `GardenViewModelTest`.
- History UI: `HistoryRoute`, `HistoryScreen`, `HistoryUiState` (Loading, Failed, Ready.Empty, Ready.Populated, rows as `HistorySessionRow`), `HistoryViewModel`, `HistoryDurations`, `HistorySpacing`, `HistoryTestTags`, `HistorySemanticsKeys` (test only bar fraction), `CalendarChangeEffect`, `ShareSummary` and `ResourceSummaryLabels` (the `ACTION_SEND` share sheet and the summary words from string resources) in `:feature:history`. The filter lives in the ViewModel's `SavedStateHandle`. The ViewModel reads today's date from the injected `WallClock` and `ZoneProvider`: at first collection, just after each local midnight, at most every 60 seconds, and at once on resume and on the date, time and zone change broadcasts. A row shows its stored date and its time in the stored zone; an undated legacy row shows "Unknown date". Read only. Unit tests: `HistoryViewModelTest`.
- Navigation: `FocusGardenNavHost`, `TopLevelDestination` (with `AppTestTags`) and `TopLevelNavigationLayout` in `:app` `ui/navigation`. FG-10: a Material 3 `NavigationBar` below 600 dp of shell width and a `NavigationRail` at the start edge from 600 dp (`TopLevelNavigationLayout.forWidth`, JVM tested by `TopLevelNavigationLayoutTest`), over a saved enum and a `rememberSaveableStateHolder`, not navigation-compose. ViewModels come from `hiltViewModel()` with the activity as owner, so a tab switch never recreates `FocusViewModel` or touches the session. Back on Garden or History returns to Focus. The Start focusing buttons of Garden and History select Focus.
- Preferences (FG-11): `FocusPreferences` and `FocusPreferencesRepository` in `:core:domain`. `StoredFocusPreferencesRepository` (internal, on a `BooleanStore` over a private SharedPreferences file, not Room, so the schema stays at version 2) in `:core:data`, created through `FocusPreferencesFactory`. `FakeFocusPreferencesRepository` in the `:core:domain` test fixtures. UI in `:feature:focus`: `FocusPreferencesViewModel`, stateless `FocusPreferencesSheet`, `CompletionHaptic`, pure `NotificationOptIn` and `CompletionHapticRules` (`CompletionFeedbackRules.kt`), `NotificationAccess` (reads only). `FocusRoute` owns the permission launcher.
- Completion notification (FG-11): `:app` `notification/`. `CompletionNotifier` (idempotent per completion id through `NotificationLedger`; outcomes in `DispatchOutcome`), `CompletionAlarmPlanner`, `CompletionAlarmCoordinator` (started in `FocusGardenApplication`), `CompletionAlarmHandler`, the non-exported `CompletionAlarmReceiver` (Hilt `@EntryPoint`, `goAsync`), and the Android implementations in `AndroidNotifications.kt`. Bindings in `di/NotificationModule.kt`, which also provides `@ApplicationScope`. Logs go through `DiagnosticsLog` only, with no ids. Unit tests: `CompletionNotifierTest`, `CompletionAlarmTest`.
- Offline and backup: no network permission (the only runtime permission is `POST_NOTIFICATIONS`); `allowBackup="false"`, `res/xml/data_extraction_rules.xml` and `res/xml/backup_rules.xml` in `:app` exclude all app data from cloud backup and device transfer. `OfflinePolicyTest` checks it.
- Release build: `release` build type in `app/build.gradle.kts` (R8, resource shrinking, not debuggable, unsigned: no signing config or key in the repository). `app/proguard-rules.pro` holds no `-keep` rule: Room, Hilt (including the KSP generated ViewModel keeps), Compose and coroutines ship their own, and the file says how each was checked. Add only the narrowest rule, with a comment, when R8 writes `missing_rules.txt`. `ReleaseHardeningTest` (JVM) checks the build type, rule hygiene, manifest components and no signing material. `.github/scripts/check-release-apk.sh` (self test `test-check-release-apk.sh`, fixture under `.github/scripts/testdata`) reads the packaged APK with aapt2 and R8's mapping: permission and exported component allowlists, debuggable, backup, cleartext, obfuscation on, reflective classes kept. A new permission or exported component, even one a library merges in, fails it until reviewed. `.github/scripts/release-launch-smoke.sh` launches the minified APK (signed in CI with a throwaway key) and opens every tab.
- Localization and drawing rules: `LocalizationPolicyTest` in `:app` scans `:app` and the feature modules for literal UI text, a fixed `Locale`, `toString()` used as display text, plurals without `other`, unnumbered placeholders and a `Path()` created outside a `drawWithCache` cache block or `remember`. Show abbreviations ("25 min", "1 h 5 min") on screen, but give TalkBack the words through a content description; in a card with merged semantics give every child a description, because TalkBack reads descriptions instead of text. History dates, times, day names and counts go through `HistoryFormats`.
- Lint: `app/build.gradle.kts` disables only the three "newer version available" checks (`AndroidGradlePluginVersion`, `GradleDependency`, `NewerVersionAvailable`), because their result depends on the network on the day lint runs. Dependency upgrades are their own staged change. Every other lint check stays on.
- Background completion: if a session expires while the app is in the background, its completion is reconciled when the app returns to the foreground, if it has not already been recorded.
- Clock: `Clock` in `:core:domain`. `ElapsedRealtimeClock` (`SystemClock.elapsedRealtime()`) in `:app` is the bound one. `NanoTimeClock` in `:core:data` is not bound, because it stops in deep sleep on Android.
- ViewModel and ticker: `FocusViewModel` in `:feature:focus`. The ticker only triggers a redraw and asks the repository to complete an expired session. Remaining time is recomputed from the clock.
- UI: `FocusScreen`, `FocusUiState`, `TimerRing`, `FocusControls` (buttons and preset chip), `CompletionCelebration` (play once rule and the sprout), `FocusSpacing` in `:feature:focus`. Pure helpers with JVM tests: `SpokenTime`, `RingMotion`, `ReducedMotion`, `LiveStatus`, `CelebrationRules`.
- Theme: `FocusGardenTheme` in `:app` `ui/theme` (`Color.kt`, `Type.kt`, `Shape.kt`, `Theme.kt`). Light and dark schemes, no dynamic color. `:feature:focus` reads `MaterialTheme` tokens only. The window colors in `res/values*/colors.xml` must equal the Compose background (`ThemeResourcesTest`). Contrast of the schemes is checked by `ContrastTest`.
- Motion: the screen takes a stateless `reduceMotion` flag. `FocusRoute` derives it from `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` and refreshes it on resume. With it set nothing animates. The completion animation plays once per completion id (saved with `rememberSaveable`) and only when the screen watched the session run, so rotation, recreation and process restore never replay it.
- Test only semantics keys: `FocusSemanticsKeys` (ring progress, celebration growth). They are not read by accessibility services.
- Launcher icon: vector drawables and `mipmap-anydpi` in `:app` (renamed from `mipmap-anydpi-v26` in FG-12: min SDK 26 makes the qualifier redundant), with a monochrome layer.
- Test tags: `FocusTestTags` in `:feature:focus`, `GardenTestTags` in `:feature:garden`, `HistoryTestTags` in `:feature:history` and `AppTestTags` (navigation bar items) in `:app`. Use them in UI tests. With `testTagsAsResourceId` they are also the uiautomator resource ids the gate scripts use.
- Instrumented tests: `app/src/androidTest` (`LaunchSmokeTest`, `CancelConfirmationTest`, `RotationTest`, and the FG-04 Compose tests `FocusScreenLayoutTest`, `FocusScreenAccessibilityTest`, `FocusScreenMotionTest`, `ThemeSchemeTest`, which draw `FocusScreen` from a fake state, and the FG-06 tests `BottomNavigationTest` on the real app, the FG-10 `AdaptiveNavigationTest` (bar and rail chrome on fake tabs, forced sizes), `SeededNavigationTest` on an in-memory Room repository seeded with fake clocks, and `HistoryScreenTest` on fake states, and the FG-11 `FocusPreferencesTest`, and the FG-13 `DemoScreenshotTest`, skipped unless the argument `fgScreenshots=true` is given) and `core/data/src/androidTest` (Room, restart, migration and failure tests, and the FG-11 `FocusPreferencesStorageTest`). Shared repository contract tests live in `:core:domain` test fixtures and run against both repositories.

## Coding rules

- Make composables stateless where practical: state in, events out.
- Use one immutable UI state type per feature.
- Collect Flows in a lifecycle-aware way (for example `collectAsStateWithLifecycle`).
- ViewModels depend on domain contracts (interfaces), not on DAOs.
- The domain module stays pure Kotlin, with no Android dependencies.
- Inject clocks and dispatchers. Do not call system time or hard-code dispatchers in logic.
- The timer measures elapsed time through an injected monotonic clock, not wall-clock time.
- Test with fakes rather than mocks where practical.

## Branch flow

- Feature and fix branches start from `beta` and merge into `beta` by PR.
- `beta` merges into `develop` by PR.
- `develop` merges into `main` only after a physical-device test passes and the maintainer approves.
- Branch names: `feature/fg-NN-short-name`. One PR per step. Never force-push. Do not commit or push unless asked.

See `CONTRIBUTING.md`.

## Verification rule

Every PR that changes code, build files, CI or schemas adds a record `docs/verification/FG-NN-short-name.md` (template in `docs/verification/README.md`). A PR that changes only documentation needs no record: its description states that no code changed and links the CI run. When in doubt, add a record. Report a check as passed only with its command and result. A check that did not run is "not run", with the reason. Never commit raw session transcripts or personal configuration such as `.claude/settings.local.json`.

## Android toolkit assets

Installed from android-agent-toolkit, revision `527d975` (full commit `527d975bc0565fdd946471d99635b95b1227117a`, version 0.1.0-alpha.1), on 2026-12-06.

FG-07 was worked with a newer clone, at `6126e97` (full commit `6126e977a1af71caa24653e8ae47a6ba87b6224d`, plugin.json version 0.2.0-rc.1, plugin name `agent-toolkit-for-android`). The pin above was not moved; moving it is a maintainer step.

FG-08 was worked with a different clone: the plugin `agent-toolkit-for-android` from android-agent-toolkit at commit `6126e977a1af71caa24653e8ae47a6ba87b6224d` (`6126e97`, version 0.2.0-rc.1 in its plugin manifest). The plugin names in the table below are those of the 527d975 install. Earlier stories (FG-00 to FG-06) record 527d975.

Installed how: plugin (local marketplace).

| Asset | Plugin name | Use |
|---|---|---|
| Architecture skill | `android-agent-toolkit:android-select-architecture` | Select, record and scaffold the module structure |
| Architect agent | `android-agent-toolkit:android-architect` | Read-only boundary recommendations and reviews |

Install one way only. If the app also has `.claude/agents/android-architect.md`, that project copy shadows the plugin agent.

Local plugin: treat the toolkit clone as a versioned dependency at the recorded revision. Do not edit it casually; change the toolkit upstream and move the clone to the new revision deliberately.

### Working rules

- Architecture decision record: `docs/architecture/001-architecture-decision.md`. Read it before adding a module or a cross-module dependency. Changing the structure means updating the record first.
- Use the architecture skill, by its plugin name, when establishing or revisiting the module structure. Use the architect agent, by its plugin name, when a second opinion or a boundary review is wanted; it reports and does not edit.
- Report a build, test or device check as passed only with the command and its result. A check that could not run is "not run", with the reason.

### Project facts

- Base package: `org.synchz.focusgarden`
- Build: `./gradlew :app:assembleDebug`. Release (unsigned, R8): `./gradlew :app:assembleRelease`, then `.github/scripts/check-release-apk.sh app` (needs `ANDROID_HOME` or `AAPT2`)
- Unit tests: `./gradlew :core:domain:test testDebugUnitTest` (`:core:data` is an Android library, so it has no `test` task). This also runs the JVM tests in `:feature:focus`, `:feature:garden`, `:feature:history` and `:app`
- Lint: `./gradlew lintDebug lintRelease`
- Instrumented tests in `:app` and `:core:data` (needs a running emulator or device): `./gradlew connectedDebugAndroidTest`
- Architecture check: `.github/scripts/check-architecture.sh`. Its test: `.github/scripts/test-check-architecture.sh`
- CI (`.github/workflows/android-ci.yml`): job `build` runs the architecture check self test, the architecture check, the demo screenshot script self test (`test-capture-demo-screenshots.sh`, fake adb), the release APK check self test, the process death smoke dialog handling self test (`test-process-death-smoke.sh`, fake adb), unit tests, the strict schema check, lint (debug and release), the debug APK with a checksum, and the unsigned release APK with R8, its check, a checksum and an artifact with the R8 mapping files. Job `emulator-launch` runs an API 34 emulator, first the demo screenshots (`capture-demo-screenshots.sh` runs `DemoScreenshotTest` with `-e fgScreenshots true`: Focus idle and running, Garden, History in light and dark from seeded in-memory Room, uploaded as the `focus-garden-screenshots` artifact; demo evidence, not reference images), then the launch smoke, the process death smoke in a strict background kill scenario and a separate force-stop scenario, the instrumented tests in `:app` and `:core:data`, and last the release launch smoke on the minified APK. `.github/workflows/emulator-gate.yml` runs `.github/scripts/emulator-gate.sh` on API 26, 34 and 36 (PRs into `develop` and `main`, and PRs into `beta` that change the gate files): launch smoke, instrumented tests and the user flow in `emulator-gate-flow.sh` (stages a to g, g being the bottom navigation check after the reboot).
- Environment notes: JDK 17, Android SDK 36, CI on GitHub Actions. The workstation used so far has JDK 21 and does not run Gradle; CI does the builds.
