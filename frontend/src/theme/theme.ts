import '@fontsource-variable/bricolage-grotesque';
import '@fontsource-variable/jetbrains-mono';
import type { CSSProperties } from 'react';
import { deDE, enUS } from '@mui/material/locale';
import { createTheme, type Theme } from '@mui/material/styles';

/**
 * Kasper design tokens. See DESIGN.md for the reasoning.
 * Ink navy carries text and primary actions in light mode; "lamp" yellow is the signature
 * accent (the watchman's lamp) and becomes the primary action color in dark mode.
 */
export const tokens = {
  ink: '#0E1726',
  inkSoft: '#1C2840',
  lamp: '#FFC93C',
  lampDeep: '#E0A800',
  lampEdge: '#A87800',
  paper: '#F3F5F8',
  surface: '#FFFFFF',
  subtle: '#F8F9FB',
  muted: '#4B5567',
  rule: '#CBD2DC',
  ruleStrong: '#B9C1CE',
  outline: '#848D9C',
  night: '#0A0F18',
  nightSurface: '#111926',
  nightRaised: '#172133',
  nightSubtle: '#141D2B',
  nightText: '#E7EAF0',
  nightMuted: '#9DA7B6',
  nightRule: '#2C3952',
  nightRuleStrong: '#36435C',
  nightOutline: '#66728A',
} as const;

export const fonts = {
  display: '"Bricolage Grotesque Variable", "Segoe UI", system-ui, sans-serif',
  mono: '"JetBrains Mono Variable", ui-monospace, "SFMono-Regular", Menlo, monospace',
};

/** Radius scale tied to hierarchy: controls < panels < overlays. Badges use `sm`. */
export const radius = { sm: 4, md: 6, lg: 10, xl: 14 } as const;

/** Content width of the logged-in app; the header aligns to the same column. */
export const PAGE_MAX_WIDTH = 1360;

/**
 * Status tones. Severity levels plus end of life, "ok" (no findings) and "unrated".
 * `fg` is text/icon color, `bg` the soft badge fill, `border` the soft badge outline,
 * `solid`/`onSolid` the filled treatment (used for critical only, to add a non-color cue).
 * Every `fg` reaches at least 5.4:1 on `bg`, surface and paper in both schemes.
 */
export type ToneName = 'critical' | 'high' | 'moderate' | 'low' | 'eol' | 'ok' | 'unrated';

export interface ToneColors {
  fg: string;
  bg: string;
  border: string;
  solid: string;
  onSolid: string;
}

type ToneSet = Record<ToneName, ToneColors>;

const lightTones: ToneSet = {
  critical: { fg: '#A3122B', bg: '#FDE9EC', border: '#F5B8C2', solid: '#B4132F', onSolid: '#FFFFFF' },
  high: { fg: '#A93A0B', bg: '#FDEDE4', border: '#F4C3A8', solid: '#A93A0B', onSolid: '#FFFFFF' },
  moderate: { fg: '#855100', bg: '#FDF1D3', border: '#EED08A', solid: '#855100', onSolid: '#FFFFFF' },
  low: { fg: '#2D52B5', bg: '#EAF0FD', border: '#BFCEF5', solid: '#2D52B5', onSolid: '#FFFFFF' },
  eol: { fg: '#6E3A99', bg: '#F2EAFA', border: '#D7C1EC', solid: '#6E3A99', onSolid: '#FFFFFF' },
  ok: { fg: '#0F6E52', bg: '#E2F3EC', border: '#A9DCC6', solid: '#0F6E52', onSolid: '#FFFFFF' },
  unrated: { fg: '#4B5567', bg: '#EDF0F4', border: '#D2D8E1', solid: '#4B5567', onSolid: '#FFFFFF' },
};

const darkTones: ToneSet = {
  critical: { fg: '#FF9AA6', bg: '#3A1720', border: '#6B2A38', solid: '#FF8F9C', onSolid: tokens.night },
  high: { fg: '#FFAD80', bg: '#37200F', border: '#66391B', solid: '#FFAD80', onSolid: tokens.night },
  moderate: { fg: '#F7CB63', bg: '#33280D', border: '#5E4A18', solid: '#F7CB63', onSolid: tokens.night },
  low: { fg: '#A4BCFF', bg: '#1A2647', border: '#2F4377', solid: '#A4BCFF', onSolid: tokens.night },
  eol: { fg: '#D5B0F7', bg: '#2A1D3C', border: '#4A3466', solid: '#D5B0F7', onSolid: tokens.night },
  ok: { fg: '#6FD9A5', bg: '#0F2E23', border: '#1E5340', solid: '#6FD9A5', onSolid: tokens.night },
  unrated: { fg: '#B4BDCB', bg: '#1E293B', border: '#334158', solid: '#B4BDCB', onSolid: tokens.night },
};

/** Raw tone values, for the rare non-`sx` context. Prefer `sx={{ color: 'tone.critical.fg' }}`. */
export const toneTokens = { light: lightTones, dark: darkTones } as const;

/**
 * Elevation, tinted toward ink in light mode and plain black (stronger) in dark mode.
 * 1: resting panels; 2: hover / sticky header; 3: menus, popovers; 4: dialogs, drawers.
 */
const lightElevation = {
  1: '0 1px 2px rgb(14 23 38 / 0.05), 0 1px 1px rgb(14 23 38 / 0.03)',
  2: '0 2px 4px -1px rgb(14 23 38 / 0.06), 0 6px 16px -4px rgb(14 23 38 / 0.10)',
  3: '0 10px 28px -8px rgb(14 23 38 / 0.20), 0 2px 6px rgb(14 23 38 / 0.06)',
  4: '0 28px 56px -16px rgb(14 23 38 / 0.32), 0 4px 12px rgb(14 23 38 / 0.08)',
};
const darkElevation = {
  1: '0 1px 2px rgb(0 0 0 / 0.40)',
  2: '0 2px 4px -1px rgb(0 0 0 / 0.40), 0 8px 18px -4px rgb(0 0 0 / 0.50)',
  3: '0 12px 30px -8px rgb(0 0 0 / 0.65), 0 2px 6px rgb(0 0 0 / 0.40)',
  4: '0 30px 60px -16px rgb(0 0 0 / 0.75), 0 4px 12px rgb(0 0 0 / 0.40)',
};

/** CSS var for an elevation level; works in both color schemes. Same as `boxShadow: 1..4` mapping below. */
export const elevation = (level: 1 | 2 | 3 | 4) => `var(--mui-palette-elevation-${level})`;

/** MUI's 25 shadow slots collapse onto the 4 levels (Menu uses 8, Drawer 16, Dialog 24). */
const shadows = Array.from({ length: 25 }, (_v, i) => {
  if (i === 0) return 'none';
  if (i === 1) return elevation(1);
  if (i <= 4) return elevation(2);
  if (i <= 12) return elevation(3);
  return elevation(4);
}) as Theme['shadows'];

declare module '@mui/material/styles' {
  interface TypeBackground {
    sunken: string;
    subtle: string;
    raised: string;
  }
  interface Palette {
    lamp: Palette['primary'];
    tone: ToneSet;
    elevation: Record<1 | 2 | 3 | 4, string>;
    dividerStrong: string;
    selectedBg: string;
    selectedHoverBg: string;
  }
  interface PaletteOptions {
    lamp?: PaletteOptions['primary'];
    tone?: ToneSet;
    elevation?: Record<1 | 2 | 3 | 4, string>;
    dividerStrong?: string;
    selectedBg?: string;
    selectedHoverBg?: string;
  }
  interface TypographyVariants {
    display1: CSSProperties;
    display2: CSSProperties;
    eyebrow: CSSProperties;
  }
  interface TypographyVariantsOptions {
    display1?: CSSProperties;
    display2?: CSSProperties;
    eyebrow?: CSSProperties;
  }
}

declare module '@mui/material/Typography' {
  interface TypographyPropsVariantOverrides {
    display1: true;
    display2: true;
    eyebrow: true;
  }
}

const reducedMotion = '@media (prefers-reduced-motion: reduce)';

const ALERT_TONES = { error: 'critical', warning: 'moderate', success: 'ok', info: 'low' } as const;

const darkAlert = {
  errorFilledBg: '#F97066',
  warningFilledBg: '#F5B54A',
  successFilledBg: '#47CD89',
  infoFilledBg: '#8DA9F5',
  errorFilledColor: tokens.night,
  warningFilledColor: tokens.night,
  successFilledColor: tokens.night,
  infoFilledColor: tokens.night,
  errorStandardBg: darkTones.critical.bg,
  warningStandardBg: darkTones.moderate.bg,
  successStandardBg: darkTones.ok.bg,
  infoStandardBg: darkTones.low.bg,
  errorColor: darkTones.critical.fg,
  warningColor: darkTones.moderate.fg,
  successColor: darkTones.ok.fg,
  infoColor: darkTones.low.fg,
  errorIconColor: darkTones.critical.fg,
  warningIconColor: darkTones.moderate.fg,
  successIconColor: darkTones.ok.fg,
  infoIconColor: darkTones.low.fg,
};

export const selectedIndicator = {
  content: '""',
  position: 'absolute',
  left: 0,
  top: 6,
  bottom: 6,
  width: 3,
  borderRadius: 3,
  backgroundColor: 'var(--mui-palette-primary-main)',
} as const;

export function selectableItemStyles(selected: string, focused: string) {
  return {
    [`&${focused}`]: { backgroundColor: 'transparent' },
    '&:hover': { backgroundColor: 'var(--mui-palette-action-hover)' },
    [`&${selected}, &${selected}${focused}`]: {
      backgroundColor: 'var(--mui-palette-selectedBg)',
      '&::before': selectedIndicator,
    },
    [`&${selected}:hover`]: { backgroundColor: 'var(--mui-palette-selectedHoverBg)' },
  };
}

export const neutralTile = (theme: Theme) => ({
  border: '1px solid',
  borderColor: 'var(--mui-palette-divider)',
  backgroundColor: 'var(--mui-palette-background-sunken)',
  color: 'var(--mui-palette-text-secondary)',
  ...theme.applyStyles('dark', {
    borderColor: tokens.nightRuleStrong,
    backgroundColor: tokens.nightRaised,
  }),
});

export const focusRing = {
  outline: '2px solid var(--mui-palette-primary-main)',
  outlineOffset: 2,
} as const;

function buildTheme(...locales: object[]) {
  return createTheme({
    cssVariables: { colorSchemeSelector: 'data-mui-color-scheme' },
    colorSchemes: {
      light: {
        palette: {
          primary: { main: tokens.ink, light: tokens.inkSoft, contrastText: '#FFFFFF' },
          secondary: { main: '#2F5BD3' },
          lamp: { main: tokens.lamp, dark: tokens.lampEdge, contrastText: tokens.ink },
          error: { main: '#B42318' },
          warning: { main: '#A15C07' },
          success: { main: '#13795B' },
          info: { main: '#2F5BD3' },
          background: { default: tokens.paper, paper: tokens.surface, sunken: '#E8ECF2', subtle: tokens.subtle, raised: tokens.surface },
          text: { primary: tokens.ink, secondary: tokens.muted },
          divider: tokens.rule,
          dividerStrong: tokens.outline,
          selectedBg: 'rgb(14 23 38 / 0.08)',
          selectedHoverBg: 'rgb(14 23 38 / 0.12)',
          tone: lightTones,
          elevation: lightElevation,
        },
      },
      dark: {
        palette: {
          primary: { main: tokens.lamp, dark: tokens.lampDeep, contrastText: tokens.ink },
          secondary: { main: '#8DA9F5' },
          lamp: { main: tokens.lamp, dark: tokens.lampDeep, contrastText: tokens.ink },
          error: { main: '#F97066' },
          warning: { main: '#F5B54A' },
          success: { main: '#47CD89' },
          info: { main: '#8DA9F5' },
          background: {
            default: tokens.night,
            paper: tokens.nightSurface,
            sunken: '#070B12',
            subtle: tokens.nightSubtle,
            raised: tokens.nightRaised,
          },
          text: { primary: tokens.nightText, secondary: tokens.nightMuted },
          divider: tokens.nightRule,
          dividerStrong: tokens.nightOutline,
          selectedBg: 'rgb(231 234 240 / 0.14)',
          selectedHoverBg: 'rgb(231 234 240 / 0.18)',
          tone: darkTones,
          elevation: darkElevation,
          Alert: darkAlert,
        },
      },
    },
    shape: { borderRadius: radius.md },
    shadows,
    typography: {
      fontFamily: fonts.display,
      fontSize: 15,
      display1: {
        fontFamily: fonts.display,
        fontSize: 'clamp(2.75rem, 1.9rem + 3.4vw, 4.5rem)',
        fontWeight: 770,
        letterSpacing: '-0.04em',
        lineHeight: 0.96,
      },
      display2: {
        fontFamily: fonts.display,
        fontSize: 'clamp(2.1rem, 1.6rem + 2vw, 3.25rem)',
        fontWeight: 740,
        letterSpacing: '-0.03em',
        lineHeight: 1.02,
      },
      eyebrow: {
        fontFamily: fonts.display,
        fontSize: '0.75rem',
        fontWeight: 650,
        letterSpacing: '0.08em',
        lineHeight: 1.4,
        textTransform: 'uppercase',
      },
      h1: { fontWeight: 760, letterSpacing: '-0.035em', lineHeight: 0.98 },
      h2: { fontWeight: 720, letterSpacing: '-0.025em', lineHeight: 1.05 },
      h3: { fontWeight: 700, letterSpacing: '-0.02em', lineHeight: 1.1 },
      h4: { fontSize: '1.75rem', fontWeight: 700, letterSpacing: '-0.022em', lineHeight: 1.15 },
      h5: { fontSize: '1.3rem', fontWeight: 670, letterSpacing: '-0.012em', lineHeight: 1.25 },
      h6: { fontSize: '1.0625rem', fontWeight: 650, letterSpacing: '-0.005em', lineHeight: 1.35 },
      subtitle1: { fontWeight: 560 },
      subtitle2: { fontWeight: 620 },
      button: { textTransform: 'none', fontWeight: 620, letterSpacing: 0 },
      overline: { letterSpacing: '0.08em', fontWeight: 600 },
    },
    components: {
      MuiCssBaseline: {
        styleOverrides: {
          body: { fontFeatureSettings: '"ss01"', textRendering: 'optimizeLegibility' },
          '::selection': { backgroundColor: tokens.lamp, color: tokens.ink },
          // Honor reduced motion for every MUI transition and keyframe animation.
          [reducedMotion]: {
            '*, *::before, *::after': {
              animationDuration: '0.01ms !important',
              animationIterationCount: '1 !important',
              transitionDuration: '0.01ms !important',
              scrollBehavior: 'auto !important',
            },
          },
        },
      },
      MuiTypography: {
        defaultProps: {
          variantMapping: { display1: 'h1', display2: 'h2', eyebrow: 'p' },
        },
      },
      MuiButtonBase: {
        styleOverrides: {
          root: {
            '&.Mui-focusVisible': focusRing,
          },
        },
      },
      MuiButton: {
        defaultProps: { disableElevation: true, disableFocusRipple: true },
        styleOverrides: {
          root: {
            whiteSpace: 'nowrap',
            flexShrink: 0,
            borderRadius: radius.md,
            minHeight: 36,
            paddingInline: 14,
            transition: 'background-color 150ms ease-out, border-color 150ms ease-out, box-shadow 150ms ease-out, color 150ms ease-out',
          },
          sizeSmall: { minHeight: 30, paddingInline: 10 },
          sizeLarge: { minHeight: 44, paddingInline: 20, fontSize: '1rem' },
          startIcon: { marginRight: 6 },
          endIcon: { marginLeft: 6 },
          outlined: {
            borderColor: 'var(--mui-palette-dividerStrong)',
            backgroundColor: 'var(--mui-palette-background-paper)',
            '&:hover': { backgroundColor: 'var(--mui-palette-action-hover)' },
          },
          contained: ({ theme: t }) => ({
            boxShadow: 'inset 0 -1px 0 rgb(0 0 0 / 0.18)',
            '&:hover': { boxShadow: `inset 0 -1px 0 rgb(0 0 0 / 0.18), ${elevation(1)}` },
            '&.Mui-disabled': {
              backgroundColor: '#D5DBE5',
              color: '#5B667A',
              boxShadow: 'none',
              ...t.applyStyles('dark', {
                backgroundColor: '#222D42',
                color: '#8893A5',
              }),
            },
          }),
        },
      },
      MuiIconButton: {
        defaultProps: { disableFocusRipple: true },
        styleOverrides: { root: { borderRadius: radius.md + 2 } },
        variants: [{ props: { color: 'default' }, style: { color: 'var(--mui-palette-text-secondary)' } }],
      },
      MuiSwitch: {
        defaultProps: { disableFocusRipple: true },
        styleOverrides: {
          switchBase: {
            '&.Mui-focusVisible': { outline: 'none' },
            '&.Mui-focusVisible + .MuiSwitch-track': { ...focusRing, outlineOffset: 5 },
            '&:not(.Mui-checked) .MuiSwitch-thumb': {
              boxShadow: `0 0 0 1px var(--mui-palette-dividerStrong), ${elevation(1)}`,
            },
          },
          track: {
            opacity: 1,
            backgroundColor: 'var(--mui-palette-dividerStrong)',
          },
        },
      },
      MuiRadio: {
        defaultProps: { disableFocusRipple: true },
      },
      MuiCheckbox: {
        defaultProps: { disableFocusRipple: true },
      },
      MuiPaper: {
        defaultProps: { elevation: 0 },
        styleOverrides: {
          rounded: { borderRadius: radius.lg },
          outlined: { borderColor: 'var(--mui-palette-divider)', boxShadow: elevation(1) },
        },
      },
      MuiCard: {
        defaultProps: { variant: 'outlined' },
        styleOverrides: { root: { borderRadius: radius.lg } },
      },
      MuiTableContainer: {
        styleOverrides: { root: { borderRadius: radius.lg } },
      },
      MuiTableHead: {
        styleOverrides: {
          root: {
            '& .MuiTableCell-head': {
              backgroundColor: 'var(--mui-palette-background-subtle)',
            },
          },
        },
      },
      MuiTableRow: {
        styleOverrides: {
          root: {
            transition: 'background-color 120ms ease-out',
            '&.MuiTableRow-hover:hover': { backgroundColor: 'var(--mui-palette-action-hover)' },
            '.MuiTableBody-root &:last-of-type > .MuiTableCell-root': { borderBottom: 0 },
          },
        },
      },
      MuiTableCell: {
        styleOverrides: {
          root: {
            fontVariantNumeric: 'tabular-nums',
            borderColor: 'var(--mui-palette-divider)',
            paddingBlock: 14,
            paddingInline: 16,
          },
          head: {
            fontSize: '0.8125rem',
            fontWeight: 650,
            color: 'var(--mui-palette-text-secondary)',
            whiteSpace: 'nowrap',
            paddingBlock: 10,
            lineHeight: 1.4,
          },
          sizeSmall: { paddingBlock: 8, paddingInline: 12 },
          stickyHeader: { backgroundColor: 'var(--mui-palette-background-subtle)' },
        },
      },
      MuiChip: {
        styleOverrides: {
          root: { fontWeight: 600, borderRadius: radius.md },
          outlined: { borderColor: 'var(--mui-palette-dividerStrong)' },
          sizeSmall: { height: 24 },
        },
      },
      MuiTabs: {
        styleOverrides: {
          root: { minHeight: 44 },
          indicator: { height: 3, borderRadius: '3px 3px 0 0' },
        },
      },
      MuiTab: {
        defaultProps: { disableFocusRipple: true },
        styleOverrides: {
          root: {
            textTransform: 'none',
            fontWeight: 620,
            fontSize: '0.9375rem',
            minHeight: 44,
            minWidth: 0,
            paddingInline: 8,
            marginRight: 12,
            borderRadius: radius.md,
            '&.Mui-focusVisible': { outlineOffset: -2 },
            color: 'var(--mui-palette-text-secondary)',
            '&:hover': { color: 'var(--mui-palette-text-primary)' },
            '&.Mui-selected': { color: 'var(--mui-palette-text-primary)' },
          },
        },
      },
      MuiTextField: {
        defaultProps: { fullWidth: true },
      },
      MuiOutlinedInput: {
        styleOverrides: {
          root: {
            borderRadius: radius.md,
            backgroundColor: 'var(--mui-palette-background-paper)',
            '& .MuiOutlinedInput-notchedOutline': { borderColor: 'var(--mui-palette-dividerStrong)' },
            '&:hover:not(.Mui-focused):not(.Mui-disabled):not(.Mui-error) .MuiOutlinedInput-notchedOutline': {
              borderColor: 'var(--mui-palette-text-secondary)',
            },
          },
        },
      },
      MuiInputLabel: {
        styleOverrides: { root: { fontWeight: 520 } },
      },
      MuiTooltip: {
        defaultProps: { enterDelay: 300 },
        styleOverrides: {
          tooltip: ({ theme: t }) => ({
            backgroundColor: tokens.ink,
            color: '#FFFFFF',
            fontSize: '0.8125rem',
            fontWeight: 500,
            lineHeight: 1.45,
            borderRadius: radius.md,
            padding: '6px 10px',
            boxShadow: elevation(3),
            ...t.applyStyles('dark', {
              backgroundColor: tokens.nightText,
              color: tokens.ink,
            }),
          }),
          arrow: ({ theme: t }) => ({
            color: tokens.ink,
            ...t.applyStyles('dark', { color: tokens.nightText }),
          }),
        },
      },
      MuiBackdrop: {
        styleOverrides: {
          root: ({ theme: t }) => ({
            '&:not(.MuiBackdrop-invisible)': {
              backgroundColor: 'rgb(10 15 24 / 0.5)',
              ...t.applyStyles('dark', { backgroundColor: 'rgb(0 0 0 / 0.66)' }),
            },
          }),
        },
      },
      MuiDialog: {
        defaultProps: { fullWidth: true, maxWidth: 'sm' },
        styleOverrides: {
          paper: ({ theme: t }) => ({
            borderRadius: radius.xl,
            border: '1px solid var(--mui-palette-divider)',
            backgroundImage: 'none',
            ...t.applyStyles('dark', {
              backgroundColor: tokens.nightRaised,
              borderColor: tokens.nightRuleStrong,
            }),
          }),
        },
      },
      MuiDialogTitle: {
        styleOverrides: {
          root: { fontSize: '1.25rem', fontWeight: 690, letterSpacing: '-0.012em', paddingTop: 22, paddingBottom: 8 },
        },
      },
      MuiDialogActions: {
        styleOverrides: { root: { padding: '12px 24px 20px', gap: 8, '& > :not(style) ~ :not(style)': { marginLeft: 0 } } },
      },
      MuiDrawer: {
        styleOverrides: {
          paper: {
            backgroundImage: 'none',
            borderColor: 'var(--mui-palette-divider)',
          },
          anchorRight: { '& > .MuiDrawer-paper': { borderLeft: '1px solid var(--mui-palette-divider)' } },
          anchorLeft: { '& > .MuiDrawer-paper': { borderRight: '1px solid var(--mui-palette-divider)' } },
        },
      },
      MuiPopover: {
        styleOverrides: {
          paper: {
            borderRadius: radius.lg,
            border: '1px solid var(--mui-palette-divider)',
            backgroundImage: 'none',
          },
        },
      },
      MuiMenu: {
        styleOverrides: { list: { padding: 4 } },
      },
      MuiMenuItem: {
        styleOverrides: {
          root: {
            borderRadius: radius.md,
            minHeight: 38,
            gap: 4,
            '&.Mui-focusVisible': { outlineOffset: -2 },
            ...selectableItemStyles('.Mui-selected', '.Mui-focusVisible'),
          },
        },
      },
      MuiListItemButton: {
        styleOverrides: {
          root: {
            '&.Mui-focusVisible': { outlineOffset: -2 },
            ...selectableItemStyles('.Mui-selected', '.Mui-focusVisible'),
          },
        },
      },
      MuiListItemIcon: {
        styleOverrides: { root: { minWidth: 32, color: 'inherit' } },
      },
      MuiAlert: {
        styleOverrides: {
          root: ({ theme: t, ownerState }) => {
            const severity = ownerState.color ?? ownerState.severity ?? 'success';
            const tone = severity in ALERT_TONES ? ALERT_TONES[severity as keyof typeof ALERT_TONES] : null;
            return {
              borderRadius: radius.lg,
              alignItems: 'center',
              ...(ownerState.variant === 'standard' && tone
                ? t.applyStyles('dark', { border: `1px solid var(--mui-palette-tone-${tone}-border)` })
                : {}),
            };
          },
        },
      },
      MuiSkeleton: {
        styleOverrides: { rounded: { borderRadius: radius.md } },
      },
      MuiBreadcrumbs: {
        styleOverrides: { root: { fontSize: '0.875rem' }, separator: { marginInline: 6 } },
      },
      // In-text links share the ink color with body text in light mode, so they are always underlined
      // (MUI draws the line at 40% of the link color, full color on hover). Navigation and chrome
      // links (header nav, footer, breadcrumbs, table rows) opt out with `underline="hover"`.
      MuiLink: {
        defaultProps: { underline: 'always' },
        styleOverrides: {
          root: { textUnderlineOffset: '0.2em', textDecorationThickness: '1px', '&:hover': { textDecorationThickness: '2px' } },
        },
      },
      MuiAvatar: {
        styleOverrides: { root: { fontWeight: 700 } },
      },
    },
  }, ...locales);
}

export const theme = buildTheme(enUS);

export const themeDe = buildTheme(deDE);
