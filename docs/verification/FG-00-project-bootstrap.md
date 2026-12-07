# FG-00: Project bootstrap
Date: 2026-12-06
Verified bootstrap commit: 171abf8 (feature/fg-00-project-bootstrap). Later commits on this branch change only verification records.
Toolkit commit: 527d975bc0565fdd946471d99635b95b1227117a (develop branch, version 0.1.0-alpha.1)
Claude Code version: 2.1.332
Claude model: claude-sonnet-5-5

## Capability invoked
Skill: none invoked. Discovery only (see Verification).
Agent: none invoked. Discovery only (see Verification).

The plan's bootstrap-time architecture recommendation was moved to FG-01, where the android-select-architecture skill and the android-architect agent were invoked; this PR records discovery only.

## Files changed
- README.md (replaced the one-line file)
- LICENSE (Apache License 2.0, copyright 2026 synchz)
- .gitignore
- CLAUDE.md (app instructions plus the toolkit consumer guidance section)
- CONTRIBUTING.md
- docs/architecture/README.md
- docs/verification/README.md
- docs/verification/FG-00-project-bootstrap.md
- docs/verification/evidence/FG-00/branch-protection.json
- docs/verification/evidence/FG-00/clean-install-recheck.log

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
- Status: MET for `main` and `develop` since 2026-12-07 (after the repository was made public).
- Settings on both branches: pull request required before merging (0 required approvals), force pushes blocked, deletions blocked. Admins are not enforced, linear history is not required, signed commits are not required.
- Command: `gh api repos/synchz/focus-garden-android/branches/<branch>/protection`, captured 2026-12-07 12:00 IST (IST is UTC+05:30).
- Evidence: `docs/verification/evidence/FG-00/branch-protection.json` (sanitized: the `url` fields are removed).
- `beta` returns HTTP 404 "Branch not protected". It is intentionally unprotected: it is the integration branch for feature pull requests, and changes still land on it through pull requests by process. This is a documented scope decision, not an exception to the criterion, because the criterion names `main` and `develop`.
- History: earlier, on 2026-12-06, the host returned HTTP 403 for the private repository and the rule was followed by process until then.

### Personal settings
- Command: `git check-ignore -v .claude/settings.local.json`
- Result: `.gitignore:41:.claude/*.local.*	.claude/settings.local.json` (the file is ignored).
- Command: `git ls-files .claude/settings.local.json`
- Result: no output (the file is not tracked).

### Toolkit revision and clean install recheck
- Source: fresh clone of https://github.com/synchz/android-agent-toolkit, checked out detached at 527d975bc0565fdd946471d99635b95b1227117a. Captured 2026-12-07 12:00 IST.
- `git rev-parse HEAD` equals the pin: 527d975bc0565fdd946471d99635b95b1227117a.
- `git status --porcelain`: empty.
- `git ls-files --others --ignored --exclude-standard`: empty (no ignored or untracked files).
- `git diff --stat 527d975`: empty (the tree equals the pinned commit).
- `python3 scripts/aat.py validate --root .`: exit 0.
- `claude plugin marketplace add <toolkit clone> --scope local` and `claude plugin install android-agent-toolkit@android-agent-toolkit --scope local`, into an empty consumer directory: exit 0 for both.
- `claude plugin list`: version 0.1.0-alpha.1, "Read from: <toolkit clone>" (the plugin's resolved source location), scope local, status enabled.
- The clone is still clean after the install (`git status --porcelain` empty).
- Note: the original 2026-12-06 install used an earlier clone at the same commit. This recheck re-establishes that the installed contents equal the pinned commit.
- Evidence: `docs/verification/evidence/FG-00/clean-install-recheck.log`.

## Review findings
None recorded for this PR.

## Manual interventions
- Repository creation, the bootstrap commit and branch creation were done by hand with `gh` and `git`.
- The plugin was installed with the documented install block from the toolkit's `docs/installation.md`.

## Known limitations
- `beta` is not protected by the host (documented scope decision, see Branch protection). `main` and `develop` do not require approvals and do not enforce admins.
- No Android build, unit test or device check has run; there is nothing to build yet.
- The skill and agent were discovered, not invoked (evidence level 2).
- The plugin validator reports `ICON_MISSING` for the toolkit. This is outside this repository.
- The toolkit is pre-release (0.1.0-alpha.1).

## Verdict
PASS for the bootstrap files and discovery. Per acceptance criterion:
- Separate consumer repository: PASS
- Branch protection configured: PASS for `main` and `develop` (see Branch protection; `beta` is unprotected by design)
- Toolkit pinned to exact commit: PASS (527d975bc0565fdd946471d99635b95b1227117a)
- Local plugin installation succeeds: PASS
- Skill and agent discovered: PASS
- No personal Claude settings committed: PASS (`.claude/settings.local.json` is ignored and not tracked; see Personal settings)

Overall: PASS
Approved by: pending

## Follow-up
README.md, CLAUDE.md and the architecture index describe the bootstrap-only state and are updated by the PRs that add the scaffold and the timer engine.
