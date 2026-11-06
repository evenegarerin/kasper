# Kasper frontend

Vite + React + TypeScript + MUI. Talks to the Spring backend at `/api` (proxied to `http://localhost:8080` by the dev server).

```sh
npm ci
npm run dev                         # http://localhost:5173, needs the backend on :8080
VITE_USE_MOCKS=true npm run dev     # fully clickable app on MSW mocks, no backend
npm test && npm run lint && npm run typecheck && npm run build
```

Mock login: `demo@kasper.dev` / `correct horse battery` (`unverified@kasper.dev` shows the verification hint).
Mock data survives reloads in localStorage; reset it with `localStorage.removeItem('kasper-mock-state-v1')`.
Verification and reset links in mock mode are logged to the browser console.

Build-time settings (public, not secrets), see `.env.example`:
`VITE_USE_MOCKS`. The hook URL and SHA-256 in the setup snippet come from the backend at runtime (`GET /api/hook`).

Design decisions: see `DESIGN.md`.
