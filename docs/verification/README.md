# Verification records

Every PR that changes code, build files, CI or schemas adds one record here, named after its step, for example `FG-00-project-bootstrap.md`. A record states what was checked, how, and what the result was. A check that did not run is marked "not run", with the reason.

## Documentation-only PRs

A PR that changes only documentation (Markdown files and nothing that is built, tested or run) needs no record. Its description states that no code changed and links the CI run. If a PR touches any code, build file, CI file or schema, even one line, it needs a record. When in doubt, add a record.

## Evidence levels

| Level | Meaning |
|---|---|
| 1 | Structurally valid: the files pass structural checks. |
| 2 | Discovered: Claude Code lists the skill or agent in a session. |
| 3 | Invoked: the skill or agent was run and its output recorded. |
| 4 | Android build verified: the build and unit tests ran and passed. |
| 5 | Real-device verified: the behavior was checked on a physical device. |

A record names the highest level it reached for each claim.

## What is never committed

Raw session transcripts and personal configuration are never committed. Records hold sanitized summaries only: commands, exit codes, short result excerpts, and paths written as `<toolkit clone>` or `<app repo>`.

## Template

```markdown
# FG-NN: Title
Date:
App commit:
Toolkit commit:
Claude Code version:
Claude model:
## Capability invoked
Skill:
Agent:
## Files changed
## Verification
(Command, Exit code, Result, Artifact for each)
## Review findings
## Manual interventions
## Known limitations
## Verdict
PASS / FAIL / NOT RUN
Approved by:
```

## Records

The project has six modules (`:app`, `:feature:focus`, `:feature:garden`, `:feature:history`, `:core:domain`, `:core:data`). Each record describes the tree of its own PR, so an older record can name fewer modules. Records of open pull requests are added to this list when they merge into `beta`.

- [FG-00: Project bootstrap](FG-00-project-bootstrap.md)
- [FG-01: Architecture scaffold](FG-01-architecture-scaffold.md)
- [FG-02: Focus timer engine](FG-02-focus-timer-engine.md)
- [FG-03: Room persistence and process death recovery](FG-03-room-persistence.md)
- [FG-04: Focus screen polish](FG-04-focus-polish.md)
- [FG-05: Garden screen and Garden and History rules](FG-05-garden-and-history-rules.md)
- [FG-06: History screen, three tab navigation and API 34 emulator gate](FG-06-history-and-navigation.md)
- [FG-07: Release build with R8 and security hardening](FG-07-release-r8-security.md)
- [FG-08: Garden plant detail, milestones and accessibility polish](FG-08-garden-polish-a11y.md)
- [FG-09: Session tags, streaks, History filters, share summary and Room v3](FG-09-history-tags-streaks-room-v3.md)
- [FG-09 post-merge follow-up: fail-closed focus reads in the capture script, documentation and screenshots](FG-09-post-merge-followup.md)
- [FG-10: Adaptive navigation (bar or rail) and edge-to-edge insets](FG-10-adaptive-navigation.md)
- [FG-11: Completion feedback preferences and local completion notification](FG-11-notifications-preferences.md)
- [FG-12: Accessibility, localization and Compose drawing hardening](FG-12-a11y-l10n-perf-hardening.md)
- [FG-13: CI emulator demo screenshots](FG-13-ci-emulator-screenshots.md)
- [FG-14: README, documentation and CI screenshot showcase](FG-14-readme-docs-showcase.md)
- [N08: Emulator gate on API 26 and API 36](N08-emulator-gate.md)
- [Phone checklist before main](real-device-check.md)
- [Physical device check (2026-12-07)](physical-device-check-2026-12-07.md)
