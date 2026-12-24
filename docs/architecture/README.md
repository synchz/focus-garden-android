# Architecture

Architecture decisions live here as numbered records, for example `001-architecture-decision.md`.

- A record states the decision, the alternatives considered and the module boundaries that follow from it.
- Changing the module structure means updating the record first.
- `.github/scripts/check-architecture.sh` enforces the module boundaries of record 001 in CI.

## Index

| Record | Title | Status |
|---|---|---|
| [001](001-architecture-decision.md) | Architecture decision: six modules (`:app`, `:feature:focus`, `:feature:garden`, `:feature:history`, `:core:domain`, `:core:data`) | Accepted for scaffolding. It started with four modules; FG-05 and FG-06 added the Garden and History feature modules |
