# Contributing

## Branch flow

- Feature and fix branches start from `beta` and merge into `beta` by pull request.
- `beta` merges into `develop` by pull request.
- `develop` merges into `main` only after a physical-device test passes and the maintainer approves.

Open every pull request against `beta`. Do not push directly to `beta`, `develop` or `main`. Never force-push.

`main` and `develop` are protected by the host: a pull request is required before merging, and force pushes and deletions are blocked. `beta` is the integration branch for feature pull requests and is not protected by the host; changes still land on it through pull requests by process. See `docs/verification/FG-00-project-bootstrap.md`.

## Branch naming

Use `feature/fg-NN-short-name`, where `NN` is the step number, for example `feature/fg-00-project-bootstrap`. Fix branches use `fix/fg-NN-short-name`.

## One PR per step

Each numbered step is one PR. Keep a PR focused on its step.

## Commit messages

- Imperative mood, for example "Add bootstrap documentation".
- A short subject line, with a body only when it helps.
- No trailers, with one exception: a commit made with Claude Code ends with a blank line and the trailer `Co-Authored-By: Claude <noreply@anthropic.com>`. Commits in this repository carry it.

## Verification record

Every PR that changes code, build files, CI or schemas adds a record under `docs/verification/`, named after the step, for example `FG-00-project-bootstrap.md`. Use the template in `docs/verification/README.md`. A PR that changes only documentation needs no record: its description states that no code changed and links the CI run. When in doubt, add a record.

## Reporting checks

For each check, report:

- the command that was run,
- the exit code,
- the result: **passed**, **failed** or **not run**.

A check that did not run is "not run", with the reason. Never report a build, test or device check as passed without the command and its result.
