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

At the start of this change the repository held a README and no build files, no earlier architecture records and no other decisions to preserve.

## Decision

Use a layered multi-module structure with four modules: `:app`, `:feature:focus`, `:core:domain` and `:core:data`. This is the five-module reference variant with `:core:designsystem` deferred.

### Module graph

| Module | Plugins | Responsibility | May depend on |
|---|---|---|---|
| `:app` | Android application, Kotlin Android, Compose compiler, Hilt, KSP | Application class, single activity, Compose theme (`ui/theme`), Hilt module that binds implementations to contracts | `:feature:focus`, `:core:domain`, `:core:data` |
| `:feature:focus` | Android library, Kotlin Android, Compose compiler, Hilt, KSP | Focus screen, state holder (`@HiltViewModel`), UI state | `:core:domain` |
| `:core:domain` | Kotlin JVM | Models, repository contract, clock abstractions (`Clock`, `WallClock`, `BootIdentity`), pure session rules and restore timing | no project module |
| `:core:data` | Android library, Kotlin Android, KSP, Room plugin | Room database and `RoomFocusRepository` (Room types are `internal`), in-memory reference repository, JVM clock | `:core:domain` |

```
:app --> :feature:focus --> :core:domain
 |                              ^
 +--------> :core:data ---------+
 +--------------------------------> :core:domain
```

### Dependency rules

1. `:core:domain` applies only the Kotlin JVM plugin and has no `project(...)` dependency. Android, AndroidX, Compose, Hilt and persistence types cannot be imported there, so a violation is a compile error.
2. `:feature:focus` never depends on `:core:data` or on another feature. It sees domain contracts only.
3. `:core:data` has `:core:domain` as its only project dependency. It is an Android library with Room and KSP, and has no Hilt dependency. Room is an `implementation` dependency and its types are `internal`, so no other module can compile against Room. `:app` gets a repository only through the public factory `RoomFocusRepository.create(...)`.
4. Only `:app` sees both contracts and implementations. All bindings live in `:app` (`di/DataModule.kt`).
5. A future `:feature:garden` or `:feature:history` follows rule 2 and is joined to the others only in `:app`.
6. `:feature:focus` and `:core:domain` never reference `androidx.room`, in build files or sources. `.github/scripts/check-architecture.sh` fails if they do, and also if `:app` references Room.

### Choices recorded

- Dependency injection: Hilt. Bindings use `@Provides` in `:app` because the implementations carry no annotations. `:core:data` has no Hilt dependency. The domain module carries no DI annotations. The ViewModel is annotated in `:feature:focus`, which is why that module applies Hilt and KSP.
- Data source: `RoomFocusRepository` (bound in `:app`), stored in `focus-garden.db`. `InMemoryFocusSessionRepository` stays in `:core:data` as the fast reference implementation, with its unit tests. It is not bound in the app.
- Time: `Clock` in domain exposes monotonic elapsed milliseconds. `ElapsedRealtimeClock` in `:app` implements it with `SystemClock.elapsedRealtime()`, which keeps counting while the device sleeps. `NanoTimeClock` in data (`System.nanoTime()`) stays as a plain JVM implementation, but it is not bound in the app because it stops in deep sleep on Android. `WallClock` (`System.currentTimeMillis()`) and `BootIdentity` (`Settings.Global.BOOT_COUNT`) are domain interfaces with Android implementations in `:app`. They are used only to restore a session after process death.
- Use cases: none yet. The only operations are plain repository calls, and a use case that forwards one call would add nothing. The session state machine is a set of pure functions, `FocusRules`, in `:core:domain`, and the repository applies them atomically, so no use case is needed for it. A use case is added when a rule appears that spans more than one repository.
- Theme: `FocusGardenTheme` lives in `:app/ui/theme`.
- Build files repeat `compileSdk`, `minSdk` and the JVM target 17 across the three Android and JVM module groups. Convention plugins are deferred until the duplication costs more than it clarifies.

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

Added by FG-03. Advice from the `android-architect` agent was followed except where noted in `docs/verification/FG-03-room-persistence.md`.

- Tables: `active_session` (one row, constant primary key), `completed_session` (primary key = session id, inserted with IGNORE, so a session has at most one record) and `repository_meta` (one row: highest session id ever issued, last acknowledged completion id). Schema version 1 is exported to `core/data/schemas` and committed. There is no destructive migration fallback.
- Session ids come from the persisted counter in `repository_meta`, not from the highest stored id, because a cancelled session leaves no row and its id must not be reused after a restart.
- Atomicity: every operation holds one mutex, reads the clock once, runs its writes in one Room transaction and publishes one `FocusRepositoryState` after the commit. `state` is a state flow owned by the repository, not a Room query flow, which could show one table before the other. Once an operation holds the lock it runs in `NonCancellable`, so a cancelled caller cannot leave the published state behind the database. Each clock is read once per operation, before the transaction opens. `completeIfExpired` is called every second by the screen, so it touches the database only when a session has actually expired.
- First load: the snapshot is read from the database on a background dispatcher at start-up, and every operation waits for it. For a few milliseconds after the process starts, `state` is the empty snapshot, so the screen can flash Idle before it shows a restored session. Avoiding that needs a contract addition (an `awaitLoaded` member) and was not made.
- Restore timing (`RestoreTiming`, pure, in `:core:domain`): the database stores, for a running session, the monotonic reading, the wall clock reading and the boot count from its last start or resume. On load:
  1. Same boot (boot counts equal; if either is unknown, the current monotonic reading is not lower than the stored one): time passed is the monotonic difference.
  2. Rebooted: the monotonic clock restarted, so time passed is the wall clock difference, clamped to at least 0. It is wrong if the user changed the clock meanwhile. A reboot with an unknown boot count after the device has run longer than before cannot be detected.
  3. The time passed is banked into `accumulatedElapsedMillis` (capped at the planned length) and counting restarts at the current reading, so `FocusRules` and the screen need no change. The new readings are written back, so a second restart does not count the same time twice.
  4. A paused session gains nothing while the process was dead.
  5. An expired session is not completed by the load. The first `completeIfExpired` or other operation completes it, exactly once.
- A stored row with a preset or status value this version does not know (after a downgrade) is skipped, and an unreadable active row is dropped, so the app can still start. Renaming an enum value later needs a migration.
- Not covered: a foreground service or notification (a session whose process was killed does not alert the user), and a physical device run.

## Version baseline

All versions are declared in `gradle/libs.versions.toml`. Existence of each artifact was checked on 2026-12-06 with HTTP requests to Maven Central, Google Maven and services.gradle.org. Compatibility notes come from the published Android Gradle plugin 8.11 release notes and artifact metadata. No build had run when this was recorded.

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
| Room (runtime, ktx, compiler, testing) and the Room Gradle plugin `androidx.room` | 2.8.5 | Added in FG-03. 2.8.5 is the latest stable release in `maven-metadata.xml` on Google Maven (checked 2026-12-07); all four artifacts and the plugin marker exist there. Its POM depends on `kotlin-stdlib` 2.1.20 and coroutines 1.8.1, which Kotlin 2.2.21 and coroutines 1.10.2 satisfy. Room 2.8 generates through KSP2, the line used here (2.2.21-2.0.5). Not proven until CI builds it |
| androidx test core | 1.7.0 | Added in FG-03, for `ApplicationProvider` in the Room instrumented tests |
| navigation-compose 2.9.8 | not in the catalog | Verified to exist. Added by the change that first uses it (a second destination) |

Wrapper checksums (from services.gradle.org):

- `gradle-wrapper.jar` SHA-256: `81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f`
- `gradle-8.13-bin.zip` SHA-256 (set as `distributionSha256Sum`): `20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78`

Unproven until CI runs: that Hilt 2.57.2 runs under KSP 2.2.21-2.0.5 in this build, and that the androidx artifacts' own minimum compile SDK and AGP requirements are met. Neither was checked by a build.

## Consequences

- Sessions and history survive process death. The in-memory repository was replaced by Room by changing the binding in `:app` and the data module. `:feature:focus` did not change its dependencies or its sources.
- `:core:data` is now an Android library with KSP. Its unit tests run as `testDebugUnitTest`, not `test`, and its database tests are instrumented tests that need the emulator.
- Four modules means four build files and some repeated configuration, accepted for the enforced boundaries.
- The Focus screen drives the timer engine: start, pause, resume, cancel (after a confirmation) and completion, on the Room repository. Completion is reconciled when the app returns to the foreground.
- Checks in this repository show that boundaries are declared and compile. They do not show the design is right for the product.

## Deferred

`:core:designsystem`, Garden and History features, navigation between destinations, use cases, convention plugins, launcher icon.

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
| Feature does not see data | No `project(":core:data")` in `feature/focus/build.gradle.kts` |
| Data depends only on domain | Its only `project(...)` dependency is `:core:domain` |
| Wiring works | `./gradlew :app:assembleDebug` succeeds and the app launches to the Focus screen |
| Room stays in `:core:data` | `.github/scripts/check-architecture.sh` fails if `:feature:focus` or `:core:domain` reference `androidx.room`, or `:app` declares or imports it. `./gradlew :feature:focus:dependencies --configuration debugCompileClasspath` lists no `androidx.room` |
| Tests | `./gradlew :core:domain:test testDebugUnitTest` for JVM tests, `./gradlew :core:data:connectedDebugAndroidTest` for the Room tests on an emulator |
