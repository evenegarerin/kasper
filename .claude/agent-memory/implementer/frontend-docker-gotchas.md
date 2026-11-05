---
name: frontend-docker-gotchas
description: Pitfalls hit containerizing the Kasper frontend (Vite dead-code elimination of MSW, nginx-unprivileged tmpfs ownership, host firewall blocking container->host stubs)
metadata:
  type: project
---

- Vite 8/Rolldown does NOT constant-fold `config.useMocks` (property of an exported object) even when it is
  `import.meta.env.DEV && ...`. Code only drops from prod builds behind a literal `import.meta.env.DEV &&`
  at the use site (main.tsx dynamic import, LoginPage demo-credentials alert). Always grep `dist/` to prove it.
- Vite copies all of `public/` (incl. `mockServiceWorker.js`) to dist; a build-only plugin in vite.config.ts removes it.
- Docker `--tmpfs`/compose `tmpfs:` mounts keep the dir mode but are root-owned, so nginx-unprivileged (uid 101)
  can't render templates into a tmpfs `/etc/nginx/conf.d` under `read_only: true`. Needs `:uid=101,gid=101`.
- nginx with static `proxy_pass http://backend:8080` exits at startup if the hostname doesn't resolve.
- On this dev host the firewall drops container -> host traffic (host.docker.internal / 172.17.0.1 time out).
  Run test stubs as containers on a user-defined docker network (pinned `python:3.14-alpine`) instead.
- zsh doesn't word-split `$C` when `C="curl -sS"`; use a shell function.

**Why:** each cost a verification round on 2026-11-05.
**How to apply:** check when touching frontend/Dockerfile, frontend/docker/nginx, mock wiring or prod compose for the frontend.
