---
name: tooling-gotchas
description: just/compose pitfalls hit while wiring Kasper's prod Docker stack (positional just params, compose :? interpolation, empty env vs Spring defaults)
metadata:
  type: project
---

- `just` recipe parameters are positional: `just prod-up TAG=abc` sets TAG to the literal `TAG=abc`.
  Planner briefs write `TAG="local"` (the signature); docs must show `just prod-up <tag>`.
- Compose interpolates `${X:?}` in every file of a `-f a -f b` overlay and for `down`/`logs` too, so required
  vars must be set even when an override replaces them (prod-smoke exports fake values for that reason).
- Passing optional env as `${X:-}` sends an empty string, which beats Spring `${X:default}` placeholders;
  use the bare `X:` mapping form so the var is only passed when set.
- Verify shebang recipes with `just --dry-run <recipe> "arg with ' space" 2>&1 >/dev/null | bash -n`
  (`just --show` is uninterpolated and fails `bash -n` on `{{ }}`).

**Why:** each produced a wrong doc or silent misconfig during the 2026-11-05 deployment task.
**How to apply:** check when editing the justfile or docker-compose*.yml.
