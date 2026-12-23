# FG-07: Release build with R8 and security hardening

Date: 2026-12-24
App commit: branch `feat/fg-07-release-r8-security`, based on `beta` at 8a7fd68. The results below are for the working tree committed on that branch. PR #15 was squash-merged into `beta` as bda2f06.
Toolkit commit: 6126e977a1af71caa24653e8ae47a6ba87b6224d (plugin.json version 0.2.0-rc.1). This is the clone loaded in this session. CLAUDE.md now notes this next to its 527d975 install entry; see the known limitations.
Claude Code version: not recorded (the `claude` binary is not on the tool shell's PATH)
Claude model: claude-opus-5-5

## Capability invoked

Highest evidence level reached: 4 (Android build verified). The release build, unit tests, lint and the APK checks ran on the workstation (JDK 17.0.21, Android SDK 36, build-tools 36.0.0). Nothing ran on an emulator or a device.

Every command, skill and agent below was invoked in this session.

**Commands**

- `/agent-toolkit-for-android:inspect`, which runs `python3 <toolkit clone>/scripts/aat.py inspect --root <app repo> --format text`. Result: `support: supported`, Gradle 8.13, AGP 8.11.1, Kotlin 2.2.21, all supported.
- `/agent-toolkit-for-android:doctor`, which runs `aat.py doctor --root <app repo> --tools --format text`. Result: exit 3. The only failed required check is `claude MISSING`, even though the session itself is Claude Code. With `JAVA_HOME` and `ANDROID_HOME` exported, java, jdk 17.0.21, android-sdk, adb and emulator all report OK.

**Skills**

- `agent-toolkit-for-android:security-and-hardening`
- `agent-toolkit-for-android:shipping-and-launch`
- `agent-toolkit-for-android:gradle-build`
- `agent-toolkit-for-android:ci-cd-and-automation`

**Agents** (read-only reviews; their findings are under "Review findings")

- `agent-toolkit-for-android:android-security-reviewer`
- `agent-toolkit-for-android:android-release-engineer`

**Toolkit defects:** the defects found in the toolkit are recorded outside this repository, in the demo log `logs/FG-07/defects.md`. The toolkit was not edited.

## Design summary

### Release build type

`app/build.gradle.kts` sets:

- `isMinifyEnabled = true`, `isShrinkResources = true` and `isDebuggable = false`
- `proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")`

The release is unsigned on purpose. There is no signing config and no key in the repository.

### Keep rules

`app/proguard-rules.pro` has no `-keep` rule. It only keeps `SourceFile,LineNumberTable` (with `-renamesourcefileattribute SourceFile`) so stack traces can be retraced.

The first release build used no project rules at all. It succeeded and wrote no `missing_rules.txt`. The R8 output (`configuration.txt`, `seeds.txt`, `mapping.txt`, `usage.txt`) showed that the library rules cover everything that needs one:

- **Room 2.8.5.** room-runtime's rules include `-keep class * extends androidx.room.RoomDatabase { void <init>(); }`. `FocusDatabase_Impl` and its no-argument constructor are in `seeds.txt` and keep their name in `mapping.txt`.
- **Hilt 2.57.2.** hilt-android ships consumer rules. Dagger's KSP processor also writes `-keep,allowobfuscation,allowshrinking` for each `@HiltViewModel` into the consumer rules of `:feature:focus`, `:feature:garden` and `:feature:history`. The ViewModels are obfuscated (`FocusViewModel -> y2.S`, `GardenViewModel -> z2.t`, `HistoryViewModel -> A2.b0`). `dexdump -d classes.dex` shows the `@LazyClassKey` string constants rewritten to exactly `"y2.S"`, `"z2.t"` and `"A2.b0"`, so Hilt's map keys match the renamed classes.
- **Compose and coroutines.** The rules of the Compose BOM 2025.11.01 libraries and kotlinx-coroutines 1.10.2 (`META-INF/com.android.tools/r8/coroutines.pro`) are merged.
- **Manifest classes.** aapt2's rules from the merged manifest keep the application, activity, provider, service and receiver.

`-printconfiguration` was tried and removed: its output was identical to AGP's `configuration.txt`, which has 909 lines.

The release engineer agent searched the code for other paths that load classes by name: `Class.forName`, `ServiceLoader`, Kotlin reflection, serialization, `@Parcelize`, Room type converters and `getIdentifier`. It found none. Room stores enums as fixed integer codes (`StoredCodes.kt`). `rememberSaveable` with the `TopLevelDestination` enum relies on `Enum.valueOf`, which `proguard-android-optimize.txt` keeps for every enum.

### `ReleaseHardeningTest` (new JVM test in `:app`)

It checks:

- The release build type (comments are ignored).
- That no module build file contains signing material.
- That no `.pro` or rules file in any module has a broad rule: `-dontobfuscate`, `-dontshrink`, `-dontoptimize`, `-ignorewarnings`, `-include`, `-applymapping`, `-basedirectory`, a package-wide or global `-keep`/`-keepnames`, or `-dontwarn *`. The rule matcher has its own positive and negative cases.
- That every component in every source set manifest of every module sets `android:exported`, and that only `MainActivity` is exported.
- That no manifest sets `debuggable`, `testOnly`, `usesCleartextTraffic` or `networkSecurityConfig`.
- That the expected six modules and four manifests were read.

### `.github/scripts/check-release-apk.sh` (new)

It reads the packaged release APK (`aapt2 dump xmltree`) and R8's output, and checks:

- **R8 output.** The APK and `mapping.txt` exist and there is no `missing_rules.txt`. `FocusDatabase_Impl`, `MainActivity` and `FocusGardenApplication` keep their names. `FocusViewModel` is obfuscated, which shows that no blanket keep or `-dontobfuscate` is in effect.
- **Application attributes.** `debuggable`, `testOnly` and `usesCleartextTraffic` are absent or exactly `false`. `allowBackup` is `false`. `dataExtractionRules` and `fullBackupContent` reference resources. There is no `networkSecurityConfig`.
- **Requested permissions.** Every requested permission is on an allowlist. The list has one entry: androidx.core's `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`.
- **Declared permissions.** Every declared permission is signature level.
- **Exported components.** Every exported component is on an allowlist: `MainActivity`, and `ProfileInstallReceiver` guarded by `android.permission.DUMP`.

The check fails closed:

- Any value other than an explicit `false` counts as on.
- An allowlist entry that is missing from the APK fails, which also catches a parser that no longer understands aapt2's output.
- An aapt2 failure stops the check with an error.

### `.github/scripts/test-check-release-apk.sh` (new)

It runs 29 cases against a fake aapt2. The clean fixture is real aapt2 output from this release APK (`.github/scripts/testdata/release-manifest.xmltree.txt`). Each failing case plants one violation and prints the error it produced.

### `.github/scripts/release-launch-smoke.sh` (new)

R8 defects only show at run time. This script:

1. Installs the minified APK.
2. Runs the existing launch smoke.
3. Checks that the installed package is not `DEBUGGABLE`.
4. Opens Garden (`garden_empty`) and History (`history_empty`), which needs Hilt-created ViewModels reading Room.
5. Returns to Focus and starts a session (`focus_pause`), which writes to Room.
6. Checks after each step that the process is alive and there is no `FATAL EXCEPTION`.

### CI (`android-ci.yml`)

Job `build`:

- Runs the release check self test.
- Runs `lintDebug lintRelease` (was `lintDebug` only).
- Runs `:app:assembleRelease`, then `check-release-apk.sh`.
- Writes a SHA-256 of the release APK.
- Uploads the artifact `focus-garden-release-unsigned-apk`: the APK, its checksum, and `mapping.txt`, `configuration.txt`, `seeds.txt` and `usage.txt`. Retention is 14 days, and the step fails if the files are missing.
- The timeout goes from 30 to 40 minutes.

Job `emulator-launch`:

- Builds the release APK and signs it with a throwaway RSA key generated by `keytool` in `$RUNNER_TEMP`. The key is valid for one day, is not a secret, and is never committed or uploaded.
- Runs `release-launch-smoke.sh` last, after the instrumented tests, so its failure cannot hide their results.

### Manifest and offline audit

No source manifest changed. The merged release manifest has:

- No network permission.
- `allowBackup="false"`, with both rule files excluding every domain.
- `MainActivity` exported (launcher).
- androidx.startup's `InitializationProvider` with `exported="false"`.
- Room's `MultiInstanceInvalidationService` with `exported="false"`.
- androidx.profileinstaller's `ProfileInstallReceiver` exported but guarded by `DUMP`.

The app has no `PendingIntent`, no intent extras handling, no `Log` calls, no WebView and no JNI. `CalendarChangeEffect` registers its receiver with `RECEIVER_NOT_EXPORTED` on API 33+. Below API 33 it registers only for the protected system broadcasts `DATE_CHANGED`, `TIME_SET` and `TIMEZONE_CHANGED`, and ignores the intent's contents.

## Files changed

- Build: `app/build.gradle.kts`, `app/proguard-rules.pro` (new).
- Tests: `app/src/test/java/org/synchz/focusgarden/ReleaseHardeningTest.kt` (new).
- Scripts and CI:
  - `.github/scripts/check-release-apk.sh` (new)
  - `.github/scripts/test-check-release-apk.sh` (new)
  - `.github/scripts/testdata/release-manifest.xmltree.txt` (new)
  - `.github/scripts/release-launch-smoke.sh` (new)
  - `.github/workflows/android-ci.yml`
- Docs: `CLAUDE.md`, `docs/verification/README.md`, this record.

No change to `:core:*`, the `:feature:*` modules, the Room schema, the module structure or the architecture decision record.

## Verification

Run on the workstation with `JAVA_HOME` set to JDK 17.0.21, `ANDROID_HOME` set to the Android SDK, and `--no-daemon`. Gradle memory came from `org.gradle.jvmargs=-Xmx2g` with at most 2 workers. The final run started from `./gradlew --no-daemon clean`.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check self test | `.github/scripts/test-check-architecture.sh` | 0 | `PASS: all 37 cases met their expectation.` |
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Clean | `./gradlew --no-daemon clean` | 0 | `BUILD SUCCESSFUL` |
| Unit tests, lint, release R8 build | `./gradlew --no-daemon :core:domain:test testDebugUnitTest lintDebug lintRelease :app:assembleRelease` | 0 | `BUILD SUCCESSFUL in 1m 17s`, 463 actionable tasks |
| Unit tests (JUnit XML reports) | part of the command above | 0 | 285 tests, 0 failures, 0 errors, 0 skipped. New: `ReleaseHardeningTest` 7. `OfflinePolicyTest` 5, unchanged and passing |
| Lint | part of the command above | 0 | `:app` debug and release: 0 errors, 18 warnings each. All are dependency version notices (`AndroidGradlePluginVersion`, `GradleDependency`, `NewerVersionAvailable`) or `ObsoleteSdkInt`. None comes from FG-07 code. FG-06 had 17; the extra one is a newer upstream version notice |
| Release APK check self test | `.github/scripts/test-check-release-apk.sh` | 0 | `test-check-release-apk: 29 passed, 0 failed` |
| Release APK check | `ANDROID_HOME=<sdk> .github/scripts/check-release-apk.sh app` | 0 | `check-release-apk: all checks passed` (19 ok lines) |
| Mutation check of `ReleaseHardeningTest` | planted `-dontobfuscate` in `proguard-rules.pro` and `isShrinkResources = false`, then `./gradlew --no-daemon :app:testDebugUnitTest --tests '*ReleaseHardeningTest*'`. Files restored afterwards | 1 (expected) | `keepRulesInEveryModuleAreNarrow FAILED`, `releaseBuildTypeRunsR8AndShrinksResources FAILED` |
| CI signing step, rehearsed locally | `keytool -genkeypair ...` then `apksigner sign` and `apksigner verify -v` (build-tools 36.0.0), with the same arguments as the workflow | 0 | `Verifies`, with v2 and v3 schemes (v1 not needed for minSdk 26) |
| Workflow YAML | `python3 -c "import yaml; yaml.safe_load(open('.github/workflows/android-ci.yml'))"` | 0 | parses. `actionlint` and `shellcheck` are not installed, so they were not run |

Release artifact: `app/build/outputs/apk/release/app-release-unsigned.apk`, 1,205,973 bytes, SHA-256 `d58f97aa625bba4da6ac9eb1697ad7a3d7c3061a4831d2e1cac492bbb927402a`. `mapping.txt` has 190,482 lines. Build output is not committed.

The earlier static checks of the release APK are described under "Design summary": `dexdump` of the Hilt keys, `aapt2 dump xmltree`, `aapt2 dump permissions` and `aapt2 dump badging`.

**Run in CI:**

| Check | Where | Result |
|---|---|---|
| Release launch smoke on the minified APK | Android CI run [51433501689](https://github.com/synchz/focus-garden-android/actions/runs/51433501689), head `4351fe2`, job `emulator-launch` (job ID 158932261363, API 34 `google_apis` x86_64 emulator), step `bash .github/scripts/release-launch-smoke.sh release-smoke/app-release-smoke-signed.apk launch-evidence/release`. Read from the job log with `gh api --allow-escape-sequences repos/synchz/focus-garden-android/actions/jobs/158932261363/logs` | job `success`. Log lines: `LaunchState: COLD`, `OK: no FATAL EXCEPTION for org.synchz.focusgarden in logcat`, `OK: installed build is not debuggable`, `OK: garden_empty shown (garden)`, `OK: running, no crash after opening Garden`, `OK: history_empty shown (history)`, `OK: running, no crash after opening History`, `OK: focus_pause shown (running)`, `OK: running, no crash after starting a session`, `OK: release launch smoke passed` |
| Android CI on the final PR #15 head | Android CI run [51437373983](https://github.com/synchz/focus-garden-android/actions/runs/51437373983) (event `pull_request`), head `2171682` (2171682fc22899ad1199d3e9816f2be30d74959b), jobs `build` (job ID 158945639152), `emulator-launch` (job ID 158945638672) and `visual-evidence` (job ID 158945639054). Read with `gh run view 51437373983 -R synchz/focus-garden-android --json headSha,conclusion,jobs` and the `emulator-launch` job log with `gh api --allow-escape-sequences repos/synchz/focus-garden-android/actions/jobs/158945638672/logs` | run `success`; all three jobs `success`. The `emulator-launch` log runs `bash .github/scripts/release-launch-smoke.sh release-smoke/app-release-smoke-signed.apk launch-evidence/release` and ends with `OK: installed build is not debuggable` and `OK: release launch smoke passed` |

This is one launch on one emulator image (API 34), with empty Garden and History. It shows the keep rules are enough for that path; it does not cover API 26 or 36, a populated Garden or History, or process restore of the minified build.

**Not run:**

- `release-launch-smoke.sh` and every other emulator step, locally: emulators are not run on this workstation (story rule). CI's `emulator-launch` job runs them; the release launch smoke passed there (see "Run in CI").
- `connectedDebugAndroidTest` and the emulator gate: same reason, CI only.
- `bundleRelease` and an App Bundle size check: not in FG-07 scope.
- A signed release: no signing key exists on purpose.
- Physical device, TalkBack and real reboot runs: not done.
- `aat verify`: not run.

## Review findings

### `android-security-reviewer`: changes_requested, all addressed except where noted

Addressed:

- **Medium, the `dump permissions` exit status was ignored, so an aapt2 failure read as "no permissions".** Permissions are now parsed from the same `xmltree` dump. An aapt2 failure stops the check with an error, and an allowlisted permission that cannot be found fails.
- **Medium, only an exact `true` counted as exported, debuggable or cleartext.** Now any value other than `false` counts, and a resource reference is tested.
- **Medium, the backup rule references and `networkSecurityConfig` were not checked in the APK.** Both are checked now.
- **Low, a removed `_Impl` class exited without a message.** Fixed, and covered by the `room-impl-removed` case.
- **Low, the parser had no sanity check.** It now has positive controls and fails on stale allowlist entries.
- **Low, the declared permission's protection level was not checked.** It is now required to be signature level.
- **Low, the self test used a hand-written fixture.** It now uses the real aapt2 capture.
- **Low, the test could quietly read fewer modules or manifests.** It now asserts them and reads every source set.
- **Low, the broad rule scan had gaps** (`-include`, `-applymapping`, `-basedirectory`, enum, `@interface`, single `*`, other modules' rule files). All are covered.
- **Low, a commented-out line could satisfy the build type check.** Comments are now stripped.
- **Low, lint ran on debug only.** `lintRelease` was added.

Not changed:

- **Info, `CalendarChangeEffect` registers without a flag below API 33.** It is not changed: it receives only protected system broadcasts and ignores the intent's contents.

Accepted risks, recorded here:

- `ProfileInstallReceiver` is exported, but only behind the `DUMP` permission.
- R8 mapping files are uploaded as CI artifacts. The app has no secrets, and obfuscation is not a security control.
- Session history is not encrypted beyond the app sandbox and file-based encryption. It is low-sensitivity data.

### `android-release-engineer`: two blockers, both addressed

- **B1, the minified build is never launched.** Addressed by `release-launch-smoke.sh` in `emulator-launch`, with the throwaway signing key. It is not run locally; it passed in CI run 51433501689 (see "Run in CI") and again in run 51437373983 on the final head 2171682.
- **B2, no verification record.** Addressed by this file.
- **W1, add `lintRelease`.** Added.
- **W2, CLAUDE.md is out of date.** Updated.

Follow-ups for a later release story:

- **F1:** `versionCode` and `versionName` from a single source.
- **F2:** signing from CI secrets with Play App Signing. Relax `noSigningMaterialInAnyBuildFile` then.
- **F3:** `bundleRelease` and a bundletool size check.
- **F4:** keep the mapping file permanently for each `versionCode`.
- **F5:** a Baseline Profile.
- **F6:** check `targetSdk` 36 against the current Play requirement.
- **F7:** changelog, Data safety form and rollout plan.

## Manual interventions

- **JDK path.** `~/.gradle/gradle.properties` on the workstation points `org.gradle.java.installations.paths` at `/opt/jdk-17`, which does not exist. Builds were run with `JAVA_HOME` set to an installed JDK 17.0.21 instead. No project file was changed for this.
- **First architecture check run.** It failed because `JAVA_HOME` was not set ("could not resolve :feature:focus debugCompileClasspath"). The rerun with `JAVA_HOME` passed.
- **A parser bug, found by the check itself.** The first rewrite of `check-release-apk.sh` matched tabs with `grep -E '\t'`, which does not work. The fail-closed checks reported 8 failures instead of passing, and the parser was fixed.
- **A self test bug.** One self test case (`aapt2-fails`) stopped the runner because of an empty `grep`. The runner was fixed, and a failing case now also has to produce an `::error::` message.

## Known limitations

- The minified build has been launched only by the CI release launch smoke on API 34 (run 51433501689 on head 4351fe2, and run 51437373983 on the final head 2171682). It has not been launched on API 26 or 36, on a physical device, or with stored sessions.
- The release APK is unsigned and is not an App Bundle. It is a CI check, not a shippable release.
- `check-release-apk.sh` depends on the text format of `aapt2 dump xmltree`. A format change makes it fail (its positive controls), not pass.
- CLAUDE.md records toolkit revision 527d975 and plugin name `android-agent-toolkit`. This session used the clone at 6126e97, under both `agent-toolkit-for-android` and `android-agent-toolkit`. CLAUDE.md now has one line saying so next to the 527d975 entry; the pinned revision itself was not moved, which stays a deliberate maintainer step.

## Verdict

PASS for level 4: build, unit tests, lint, the R8 release build and the static APK checks. The release launch smoke on the API 34 emulator PASSED in CI (Android CI run 51433501689, job `emulator-launch`), and Android CI run 51437373983 on the final PR #15 head 2171682 succeeded in `build`, `emulator-launch` and `visual-evidence`. PR #15 was squash-merged into `beta` as bda2f06.
Approved by: pending maintainer review
