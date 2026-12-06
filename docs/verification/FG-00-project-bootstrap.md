# FG-00: Project bootstrap
Date: 2026-12-06
App commit: the commit that adds this file on feature/fg-00-project-bootstrap
Toolkit commit: 527d975bc0565fdd946471d99635b95b1227117a (develop branch, version 0.1.0-alpha.1)
Claude Code version: 2.1.332
Claude model: claude-sonnet-5-5

## Capability invoked
Skill: none invoked. Discovery only (see Verification).
Agent: none invoked. Discovery only (see Verification).

## Files changed
- README.md (replaced the one-line file)
- LICENSE (Apache License 2.0, copyright 2026 synchz)
- .gitignore
- CLAUDE.md (app instructions plus the toolkit consumer guidance section)
- CONTRIBUTING.md
- docs/architecture/README.md
- docs/verification/README.md
- docs/verification/FG-00-project-bootstrap.md

No Android code is added.

## Verification

Paths are written as `<toolkit clone>` and `<app repo>`. Evidence level reached: 2 (discovered). Levels 3 to 5 were not reached.

### Toolkit structural check
- Command: `python3 scripts/aat.py validate --root .` (in `<toolkit clone>`)
- Exit code: 0
- Result: passed. "structural checks passed, 0 warning(s), file set: git". This does not verify Claude discovery or Android builds.
- Artifact: toolkit-pin-checks.log (kept outside the repository)

### Toolkit environment check
- Command: `python3 scripts/aat.py doctor --root .` (in `<toolkit clone>`)
- Exit code: 0
- Result: passed. Python 3.13.5 (minimum 3.11), Claude Code 2.1.332 found and tested, 0 required prerequisites not met.
- Artifact: toolkit-pin-checks.log

### Plugin validation
- Command: `claude plugin validate . --strict` (in `<toolkit clone>`)
- Exit code: 0
- Result: passed, with one warning: `ICON_MISSING` (no plugin icon). It does not change the result. It lists the skill `android-agent-toolkit:android-select-architecture` and the agent `android-agent-toolkit:android-architect`.
- Artifact: toolkit-pin-checks.log

### Plugin install
- Commands: `claude plugin marketplace add <toolkit clone> --scope local`, then `claude plugin install android-agent-toolkit@android-agent-toolkit --scope local`, then `claude plugin list`
- Exit code: 0 for the whole block (each command runs only if the previous one succeeded).
- Result: passed. Marketplace added; plugin installed at scope local. The list shows `android-agent-toolkit@android-agent-toolkit`, version 0.1.0-alpha.1, scope local, status enabled.
- Artifact: plugin-install.log (kept outside the repository)

### Discovery in a Claude Code session
- Command: none; the session's available skill and agent listings were read, nothing was invoked.
- Exit code: not applicable
- Result: passed. Skill found: `android-agent-toolkit:android-select-architecture`. Agent type found: `android-agent-toolkit:android-architect`. No other skills or agent types from the toolkit were listed.
- Artifact: none (session transcript is not committed)

### Android build and tests
- Command: `./gradlew :app:assembleDebug`, `./gradlew testDebugUnitTest`
- Exit code: not applicable
- Result: not run. There is no Gradle project yet, and Gradle is not run on the workstation. CI uses JDK 17.
- Artifact: none

### Environment
- Workstation: JDK 21 (OpenJDK 21.0.13.1), Linux x86_64. `adb` was not on PATH.
- CI target: JDK 17 on GitHub Actions (not yet added).

### Branch protection
- Status: NOT MET.
- GitHub returns HTTP 403 "Upgrade to GitHub Pro or make this repository public" for branch protection and for rulesets on this private repository. `main` and `develop` are unprotected for now.
- The rule is followed by process (PRs only, no direct pushes, no force-push) until the repository is public or the plan changes.

## Review findings
None recorded for this PR.

## Manual interventions
- Repository creation, the bootstrap commit and branch creation were done by hand with `gh` and `git`.
- The plugin was installed with the documented install block from the toolkit's `docs/installation.md`.

## Known limitations
- Branch protection is not enforced by the host (see above).
- No Android build, unit test or device check has run; there is nothing to build yet.
- The skill and agent were discovered, not invoked (evidence level 2).
- The plugin validator reports `ICON_MISSING` for the toolkit. This is outside this repository.
- The toolkit is pre-release (0.1.0-alpha.1).

## Verdict
PASS for the bootstrap files and discovery. Per acceptance criterion:
- Separate consumer repository: PASS
- Branch protection configured: NOT MET (HTTP 403 on a private repository; followed by process)
- Toolkit pinned to exact commit: PASS (527d975bc0565fdd946471d99635b95b1227117a)
- Local plugin installation succeeds: PASS
- Skill and agent discovered: PASS
- No personal Claude settings committed: PASS (`.claude/settings.local.json` is ignored)

Overall: PASS with one criterion NOT MET (branch protection).
Approved by: pending
