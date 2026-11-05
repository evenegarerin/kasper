# Kasper frontend design notes

## Registers
- **Brand** (landing `/`): thesis "a night watchman for your dependency tree: it signs in at every push and keeps the lamp lit for months after." Dials: density 2, motion 2, departure 3.
- **Product** (`/app/**`, auth): calm, dense, neutral; color only for actions and status. Dials 4 / 1 / 1.

## Tokens (`src/theme/theme.ts`)
- `ink #0E1726`: text and primary actions in light mode; the always-dark panels (watch log, code, privacy section).
- `lamp #FFC93C`: the signature accent (the watchman's lamp). Used for alerts in the watch log, the headline marker, and the final CTA band. In dark mode it is the primary action color.
- `paper #F3F5F8` / `night #0A0F18`: page backgrounds, tinted toward the ink hue.
- Status: error = vulnerable, warning = end of life. Always paired with text and an icon, never color alone.
- Type: Bricolage Grotesque Variable for everything (tight tracking on display sizes), JetBrains Mono only for real code, purls, versions, branch names and commit hashes.
- Radius 6px base, larger (12px) for big panels. No shadows except the hero watch log.

## Patterns
- The landing page sections alternate between light and ink backgrounds; there is one primary action ("Create account"), repeated at the end.
- Numbered lists only for the real sequence (the setup steps).
- App: tables for collections, a right-side drawer for technology details, confirm dialogs for destructive actions, a snackbar for confirmations.
- Filter, view, branch and selected-node state lives in the URL (`?branch=&view=tree&kind=&findings=1&q=&node=`).
- Motion: only the watch log entrance stagger; it respects `prefers-reduced-motion`.

## Voice
- "Technologies" means packages, container images and runtimes together. A finding is either a vulnerability (advisory) or end of life.
- Buttons name the action: "Remove branch", "Create token", "Save notification settings".

## Rejected
- Dark-terminal look (near-black + acid green + mono everywhere): it's the category cliché. Mono is kept for actual code only.
- SaaS hero with stats/logo cloud: there are no real numbers to show.
