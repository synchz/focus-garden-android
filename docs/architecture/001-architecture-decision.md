# 001 Architecture decision

Status: Accepted for scaffolding

This decision was produced with the `android-agent-toolkit:android-select-architecture` skill and reviewed by the `android-agent-toolkit:android-architect` agent, both from android-agent-toolkit at commit 527d975.

## Context

Focus Garden is an offline-first Android app built with Kotlin and Jetpack Compose.

- Application ID: `org.synchz.focusgarden`. Minimum SDK 26. Compile and target SDK 36.
- Three planned features: focus timer, virtual garden, session history and progress.
- Maintained by one developer at first.
- The app is a public demonstration of android-agent-toolkit, so module boundaries must be enforced by the compiler, not only by convention, and each check must be reproducible.
- This change builds the Focus feature only, on an in-memory repository. Room persistence arrives in a separate change.

At the start of this change the repository held a README and no build files, no earlier architecture records and no other decisions to preserve.

## Decision

Use a layered multi-module structure with four modules: `:app`, `:feature:focus`, `:core:domain` and `:core:data`. This is the five-module reference variant with `:core:designsystem` deferred.

### Module graph

| Module | Plugins | Responsibility | May depend on |
|---|---|---|---|
| `:app` | Android application, Kotlin Android, Compose compiler, Hilt, KSP | Application class, single activity, Compose theme (`ui/theme`), Hilt module that binds implementations to contracts | `:feature:focus`, `:core:domain`, `:core:data` |
| `:feature:focus` | Android library, Kotlin Android, Compose compiler, Hilt, KSP | Focus screen, state holder (`@HiltViewModel`), UI state | `:core:domain` |
| `:core:domain` | Kotlin JVM | Models, repository contract, clock abstraction | no project module |
| `:core:data` | Kotlin JVM | In-memory repository, clock implementation | `:core:domain` |

```
:app --> :feature:focus --> :core:domain
 |                              ^
 +--------> :core:data ---------+
 +--------------------------------> :core:domain
```

### Dependency rules

1. `:core:domain` applies only the Kotlin JVM plugin and has no `project(...)` dependency. Android, AndroidX, Compose, Hilt and persistence types cannot be imported there, so a violation is a compile error.
2. `:feature:focus` never depends on `:core:data` or on another feature. It sees domain contracts only.
3. `:core:data` has `:core:domain` as its only project dependency. It has no Android or Hilt dependency while it is a plain JVM module.
4. Only `:app` sees both contracts and implementations. All bindings live in `:app` (`di/DataModule.kt`).
5. A future `:feature:garden` or `:feature:history` follows rule 2 and is joined to the others only in `:app`.

### Choices recorded

- Dependency injection: Hilt. Bindings use `@Provides` in `:app` because the implementations carry no annotations. The domain module carries no DI annotations. The ViewModel is annotated in `:feature:focus`, which is why that module applies Hilt and KSP.
- First data source: `InMemoryFocusSessionRepository`, backed by a `MutableStateFlow`. Sessions are lost when the process ends.
- Time: `Clock` in domain exposes monotonic elapsed milliseconds. `ElapsedRealtimeClock` in `:app` implements it with `SystemClock.elapsedRealtime()`, which keeps counting while the device sleeps. `NanoTimeClock` in data (`System.nanoTime()`) stays as a plain JVM implementation, but it is not bound in the app because it stops in deep sleep on Android.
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
| navigation-compose 2.9.8, Room 2.8.4 | not in the catalog | Verified to exist. Added by the change that first uses them (a second destination, and persistence) |

Wrapper checksums (from services.gradle.org):

- `gradle-wrapper.jar` SHA-256: `81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f`
- `gradle-8.13-bin.zip` SHA-256 (set as `distributionSha256Sum`): `20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78`

Unproven until CI runs: that Hilt 2.57.2 runs under KSP 2.2.21-2.0.5 in this build, and that the androidx artifacts' own minimum compile SDK and AGP requirements are met. Neither was checked by a build.

## Consequences

- In-memory data is lost when the process ends. Room replaces the data module's implementation and the binding in `:app` later. Feature and domain code do not change.
- `:core:data` becomes an Android library with KSP when Room arrives.
- Four modules means four build files and some repeated configuration, accepted for the enforced boundaries.
- The Focus screen drives the timer engine: start, pause, resume, cancel (after a confirmation) and completion on the in-memory repository. Completion is reconciled when the app returns to the foreground.
- Checks in this repository show that boundaries are declared and compile. They do not show the design is right for the product.

## Deferred

`:core:designsystem`, Room persistence, Garden and History features, navigation between destinations, use cases, convention plugins, launcher icon.

## Open questions and assumptions

| Question | Assumption used |
|---|---|
| Is there a minimum session length or a completed versus abandoned rule? | Not yet specified. No use case now |
| Sync or backend? | None. Offline only |
| Starting a session while one is active | The repository returns the active session unchanged, and the screen disables the Start button |
| Timer transition rules | Accepted. Natural expiry credits a session with one completion. Cancel returns to Idle without credit, unless the deadline was already reached, in which case the session is completed and credited instead. Pause, resume and cancel carry the expected session id, checked in the same atomic step as the change, so a request for an earlier session cannot change a later one. Completion acknowledgement is owned by the repository (in memory for now), so recreating the screen does not replay a completion |

The scaffold branch is merged into the FG-02 branch. Its emulator job runs the instrumented tests there: a launch smoke test, a cancel confirmation test and a rotation test. Their results are recorded in the FG-02 verification record after the first CI run.

## Checks that show the structure holds

| Rule | How to check |
|---|---|
| Domain is Android-free | `core/domain/build.gradle.kts` applies only the Kotlin JVM plugin. `./gradlew :core:domain:dependencies --configuration compileClasspath` lists no `androidx`, `com.android` or persistence artifacts |
| Feature does not see data | No `project(":core:data")` in `feature/focus/build.gradle.kts` |
| Data depends only on domain | Its only `project(...)` dependency is `:core:domain` |
| Wiring works | `./gradlew :app:assembleDebug` succeeds and the app launches to the Focus screen |
| Tests | `./gradlew :core:domain:test :core:data:test testDebugUnitTest` |
