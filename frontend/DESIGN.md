# Kasper frontend design notes

## Registers
- **Brand** (landing `/`): thesis "a night watchman for your dependency tree: it signs in at every push and keeps the lamp lit for months after." Dials: density 2, motion 2, departure 3.
- **Product** (`/app/**`, auth): calm, dense, neutral; color only for actions and status. Dials 4 / 1 / 1.

## Tokens (`src/theme/theme.ts`)
- `ink #0E1726`: text and primary actions in light mode; the always-dark panels (watch log, code, privacy section).
- `lamp #FFC93C`: the signature accent (the watchman's lamp). Used for alerts in the watch log, the headline marker, the final CTA band, the 2px lit edge on top of the app header, and the dot on empty-state tiles. In dark mode it is the primary action color.
- `paper #F3F5F8` / `night #0A0F18`: page backgrounds, tinted toward the ink hue.
- Surfaces: `background.paper` (panels), `background.subtle` (table headers; `#F8F9FB` / `#141D2B`), `background.raised` (dark only, `#172133`; dialogs), `background.sunken`. `divider` (`#CBD2DC` / `#2C3952`) for hairlines and card edges, `dividerStrong` (`#848D9C` / `#66728A`, at least 3:1 on paper and surface) for input, outlined-button, chip, switch-track and setting-card borders and tree guide lines.
- Neutral icon tiles (`IconTile`, `StatCard`) use `neutralTile`: `background.sunken` with a `divider` edge in light mode, `#172133` with a `#36435C` edge in dark mode.
- `lamp.dark` is `#A87800` in light mode (3.6:1 on paper) so lamp-filled shapes and the accent card keep a visible edge; in dark mode it stays `#E0A800`.
- Selection: menu items, list buttons (settings nav) and tree items share `selectableItemStyles`: `selectedBg` (ink 8% / text 14%) plus a 3px primary bar on the left, `selectedHoverBg` while hovered. Keyboard focus is only the 2px primary outline, never a fill. Selects and menus with a current value also show a check icon.
- Focus: one 2px `primary.main` outline (`focusRing`); focus ripples are off. Tabs, menu items and tree items draw it inset; the switch draws it around its track.
- Disabled contained buttons: `#D5DBE5` with `#5B667A` text / `#222D42` with `#8893A5` text.
- Alerts in dark mode: standard alerts use the tone `bg`/`fg` with the tone `border`; filled alerts (toasts) use the light severity colour with night text (6.9:1 or better).
- Code panels (`CodeBlock`) are scoped with `data-mui-color-scheme="dark"`, so the copy button, its focus ring and its tooltip use dark-scheme colours in both modes.
- Ecosystem badges switch to a light `hueDark` with night monogram text in dark mode.
- `index.html` loads `public/color-scheme.js` (blocking, CSP-safe) to set `data-mui-color-scheme` from `mui-mode` / `prefers-color-scheme` before React mounts, with a matching page background, so dark mode never flashes white.
- Type: Bricolage Grotesque Variable for everything, JetBrains Mono only for real code, purls, versions, branch names and commit hashes.
- Type scale: `display1` / `display2` (brand only, fluid `clamp`, tracking -0.04 / -0.03em), `h4` 28px for app page titles, `h5` 21px for empty states, `h6` 17px for section titles, body 15px, `eyebrow` 12px caps +0.08em. Use the eyebrow only where it adds context (e.g. "Repository" over a repo name), never above every heading.
- Radius scale (`radius`): sm 4, md 6 (controls, chips, badges), lg 10 (panels, cards, tables, menus), xl 14 (dialogs).
- Layout: app content is capped at `PAGE_MAX_WIDTH` (1360px) with padding 16 / 24 / 32px (xs / sm / md); the header aligns to the same column. Pages must not add their own outer padding or max width.

## Elevation
Replaces the old "no shadows" rule. Layered surfaces = hairline border + a soft shadow tinted toward ink (black and stronger in dark mode, where surfaces also get lighter as they rise). Four levels, exposed as `palette.elevation.1..4` / `elevation(n)` and mapped onto MUI's shadow slots:
1. resting panels (every `Paper variant="outlined"`, cards, tables) — `boxShadow: 1`
2. hover / raised — `boxShadow: 2`
3. menus, popovers, tooltips — MUI does this automatically
4. dialogs and drawers — automatic

Don't add hover lift to static panels; only clickable cards may go to level 2 on hover.

## Severity and status tones
`palette.tone.<name>.{fg,bg,border,solid,onSolid}`, used via `sx` (`color: 'tone.critical.fg'`) or the badge components. Severity is never shown by color alone: every tone has its own icon shape and a text label.

| Tone | Icon | Light fg on bg (on white) | Dark fg on bg (on surface) |
|---|---|---|---|
| critical (filled) | octagon ! | `#A3122B` on `#FDE9EC` 6.7 (7.8); solid `#B4132F`/white 6.8 | `#FF9AA6` on `#3A1720` 7.9 (8.8); solid `#FF8F9C`/night 8.8 |
| high | triangle ! | `#A93A0B` on `#FDEDE4` 5.6 (6.4) | `#FFAD80` on `#37200F` 8.4 (9.7) |
| moderate | circle ! | `#855100` on `#FDF1D3` 5.9 (6.6) | `#F7CB63` on `#33280D` 9.4 (11.5) |
| low | circle i | `#2D52B5` on `#EAF0FD` 6.2 (7.0) | `#A4BCFF` on `#1A2647` 7.9 (9.4) |
| eol | hourglass | `#6E3A99` on `#F2EAFA` 6.6 (7.7) | `#D5B0F7` on `#2A1D3C` 8.5 (9.6) |
| ok | check circle | `#0F6E52` on `#E2F3EC` 5.4 (6.2) | `#6FD9A5` on `#0F2E23` 8.5 (10.2) |
| unrated | question | `#4B5567` on `#EDF0F4` 6.6 (7.5) | `#B4BDCB` on `#1E293B` 7.7 (9.3) |

- End of life has its own plum tone (it is about time, not severity), so it never reads as "moderate". MUI `warning` is no longer the EOL color.
- Critical is the only filled badge, which keeps it distinct even in grayscale.
- Vulnerable counts without a known severity use the critical tone with a bug icon.

## Components (`src/components/`)
- `SeverityBadge`, `EolBadge`, `OkBadge`, generic `ToneBadge` / `ToneIcon`: status pills (sm 22px, md 26px).
- `FindingSummary`: vulnerable + EOL counts, or an explicit "No findings". It replaced the old `Findings.tsx` chips, which are gone.
- `severity.ts`: `severityRank`, `compareSeverity`, `highestSeverity`, `normalizeSeverity`, `severityTone`, `severityLabel`.
- `PageHeader` (breadcrumbs, eyebrow, title truncating with a tooltip, subtitle, actions, meta row), `SectionCard` (titled `<section>` panel), `StatCard`, `EmptyState`, `TableSkeleton` / `CardsSkeleton`.
- `IconTile`: an icon in a rounded square (default 40px, neutral subtle surface). `tone` takes a `ToneName` (auth status heroes), `accent` fills it with the lamp (the one highlighted landing step). Decorative by default; pass `decorative={false}` when the icon is labelled (`KindIcon labelled`). Use it instead of inline tile boxes. (StatCard and EmptyState keep their own borderless/lamp-dot tiles.)
- `BreakableText` inserts `<wbr>` after separators (default `/ : . @ -`; a run like `://` breaks once), so package names such as `org.apache.logging.log4j:log4j-core` wrap at separators on phones. Pair it with `overflowWrap: 'break-word'` (not `wordBreak`, which lets table columns shrink to mid-word breaks). `<wbr>` adds no characters, so copy, selection and accessible names are unchanged. Used for technology names (table, tree, drawer) and the purl.
- The `PageHeader` subtitle wraps unbreakable strings instead of overflowing; pass URLs as `<BreakableUrl url={...} />` (BreakableText with `/` only) so they break after slashes. `StatCard valueKind="word"` shrinks word values ("Critical") on phones so they stay on one line.
- `CodeBlock` highlighting is opt-in (`language="bash"`, used by the landing pre-push snippet) via refractor (Prism grammar, bash only). Tokens are `<span class="token …">` coloured through `sx` class selectors, never inline styles, so the copied and selected text stays the plain code and `lineMarkers` still sit at line ends. Colours follow GitHub's dark default syntax colours, so the snippet reads like a bash block in a README; the card is always dark, so they hold in both schemes: `#E6EDF3` default text, punctuation and flags (`-fsSL`), and the plain `$(` `)` around a command substitution; `#FF7B72` keywords and operators (`if`, `fi`, `|`, `=`, `>&2`); `#D2A8FF` commands and builtins (`curl`, `sha256sum`, `printf`, `echo`, `exit`), not bold; `#A5D6FF` strings; `#79C0FF` variables, also inside strings (`$url`, `"$@"`), and numbers; `#FFA657` assignment names (`url=`); `#8B949E` italic comments. Contrast on `night`: 16.2 / 7.6 / 9.9 / 12.5 / 9.9 / 9.9 / 6.2, all AA.
- `KindIcon` (package box, container cube, runtime chip, unknown shapes) and `EcosystemBadge` (monogram on a muted hue; no brand logos).

## Patterns
- The landing page sections alternate between light and ink backgrounds; there is one primary action ("Create account"), repeated at the end.
- The landing page opens with the hero (staggered `riseIn` entrance from `landingStyles.ts`) next to the watch log, an always-dark illustration of one repository's log that includes a sample alert email, marked "Illustration for an example repository, not real data".
- "How it works" is a four-step `<ol>` of cards (push → mapped → on file → months later); the last step, the alert, carries the lamp accent. Steps are labelled by time ("Months later"), not numbers.
- Ordered lists only for real sequences (How it works, setup). Visible step numbers only on the setup steps.
- Always-dark panels (watch log, privacy band, auth brand panel) set `data-mui-color-scheme="dark"` on the panel element. The CSS vars cascade, so tokens and badges inside get dark values in light mode too. Don't hard-code dark colors there.
- App: tables for collections (subtle header band, row hover, 14px cell padding), a right-side drawer for technology details, confirm dialogs for destructive actions, a snackbar for confirmations.
- Every app page opens with `PageHeader`; regions are `SectionCard`s or a bare table in an outlined `Paper`. Never nest cards.
- Buttons never wrap (`whiteSpace: nowrap` is in the theme); give action rows `flexWrap` instead.
- Stat cards only for real API counts; no invented numbers.
- Clean rows in technology tables stay muted ("No findings" as text); badges are reserved for findings.
- Filter, view, branch and selected-node state lives in the URL (`?branch=&view=tree&kind=&findings=1&q=&node=`).
- Links: in light mode the link color is the same ink as body text, so `MuiLink` defaults to `underline="always"` (40% decoration color, 0.2em offset, full color and 2px on hover). Navigation and chrome links (landing header and footer, breadcrumbs, table row names) opt out with `underline="hover"`.
- Settings: sections on the right, with a sticky in-page section nav on the left at lg+. `useScrollSpy` (`src/components/useScrollSpy.ts`, IntersectionObserver, no scroll listeners) marks the section in view with `selected` and `aria-current="location"`; it respects the 84px header offset, picks the last section at page bottom, and only runs while the nav is visible. Links are plain `#hash` anchors with instant (not smooth) scrolling.
- Motion: the hero entrance and watch log stagger on the landing page; in the app, `src/features/repos/motion.ts` `enter(index)` gives lists and cards a 220ms fade-up, staggered 35ms and capped at 8 items. Plus 120–180ms ease-out feedback (row hover, button states, the nav indicator). `prefers-reduced-motion` turns all transitions and animations off globally (CssBaseline).
- Header: sticky and translucent (paper at 82% with blur), lamp edge on top, active nav marked by a 3px primary bar on the header's bottom edge plus `aria-current`. Below 600px the nav collapses into a menu button.

## Voice
- "Technologies" means packages, container images and runtimes together. A finding is either a vulnerability (advisory) or end of life.
- Buttons name the action: "Remove branch", "Create token", "Save notification settings".

## Rejected
- Glassmorphism beyond the app header, gradient washes, and hover lift on every card: decoration without meaning.
- Severity shown by color alone, or EOL reusing the amber "moderate" color.
- Dark-terminal look (near-black + acid green + mono everywhere): it's the category cliché. Mono is kept for actual code only.
- SaaS hero with stats/logo cloud: there are no real numbers to show.
