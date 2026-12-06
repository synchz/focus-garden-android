# Contributing

## Branch flow

- Feature and fix branches start from `beta` and merge into `beta` by pull request.
- `beta` merges into `develop` by pull request.
- `develop` merges into `main` only after a physical-device test passes and the maintainer approves.

Open every pull request against `beta`. Do not push directly to `beta`, `develop` or `main`. Never force-push.

Branch protection is not enabled on this repository for now (the hosting plan does not allow it for a private repository). The rules above are followed by process until that changes. See `docs/verification/FG-00-project-bootstrap.md`.

## Branch naming

Use `feature/fg-NN-short-name`, where `NN` is the step number, for example `feature/fg-00-project-bootstrap`. Fix branches use `fix/fg-NN-short-name`.

## One PR per step

Each numbered step is one PR. Keep a PR focused on its step.

## Commit messages

- Imperative mood, for example "Add bootstrap documentation".
- A short subject line, with a body only when it helps.
- No trailers.

## Verification record

Every PR adds a record under `docs/verification/`, named after the step, for example `FG-00-project-bootstrap.md`. Use the template in `docs/verification/README.md`.

## Reporting checks

For each check, report:

- the command that was run,
- the exit code,
- the result: **passed**, **failed** or **not run**.

A check that did not run is "not run", with the reason. Never report a build, test or device check as passed without the command and its result.
