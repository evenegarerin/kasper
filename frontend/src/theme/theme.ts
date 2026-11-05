import '@fontsource-variable/bricolage-grotesque';
import '@fontsource-variable/jetbrains-mono';
import { createTheme } from '@mui/material/styles';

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
  paper: '#F3F5F8',
  surface: '#FFFFFF',
  muted: '#4B5567',
  rule: '#D9DEE6',
  night: '#0A0F18',
  nightSurface: '#111926',
  nightRaised: '#172133',
  nightText: '#E7EAF0',
  nightMuted: '#9DA7B6',
  nightRule: '#253046',
} as const;

export const fonts = {
  display: '"Bricolage Grotesque Variable", "Segoe UI", system-ui, sans-serif',
  mono: '"JetBrains Mono Variable", ui-monospace, "SFMono-Regular", Menlo, monospace',
};

declare module '@mui/material/styles' {
  interface TypeBackground {
    sunken: string;
  }
  interface Palette {
    lamp: Palette['primary'];
  }
  interface PaletteOptions {
    lamp?: PaletteOptions['primary'];
  }
}

export const theme = createTheme({
  cssVariables: { colorSchemeSelector: 'data-mui-color-scheme' },
  colorSchemes: {
    light: {
      palette: {
        primary: { main: tokens.ink, light: tokens.inkSoft, contrastText: '#FFFFFF' },
        secondary: { main: '#2F5BD3' },
        lamp: { main: tokens.lamp, dark: tokens.lampDeep, contrastText: tokens.ink },
        error: { main: '#B42318' },
        warning: { main: '#A15C07' },
        success: { main: '#13795B' },
        info: { main: '#2F5BD3' },
        background: { default: tokens.paper, paper: tokens.surface, sunken: '#E8ECF2' },
        text: { primary: tokens.ink, secondary: tokens.muted },
        divider: tokens.rule,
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
        background: { default: tokens.night, paper: tokens.nightSurface, sunken: '#070B12' },
        text: { primary: tokens.nightText, secondary: tokens.nightMuted },
        divider: tokens.nightRule,
      },
    },
  },
  shape: { borderRadius: 6 },
  typography: {
    fontFamily: fonts.display,
    fontSize: 15,
    h1: { fontWeight: 760, letterSpacing: '-0.035em', lineHeight: 0.98 },
    h2: { fontWeight: 720, letterSpacing: '-0.025em', lineHeight: 1.05 },
    h3: { fontWeight: 700, letterSpacing: '-0.02em', lineHeight: 1.1 },
    h4: { fontSize: '1.6rem', fontWeight: 680, letterSpacing: '-0.015em' },
    h5: { fontSize: '1.25rem', fontWeight: 650 },
    h6: { fontSize: '1.05rem', fontWeight: 650 },
    subtitle2: { fontWeight: 620 },
    button: { textTransform: 'none', fontWeight: 620, letterSpacing: 0 },
    overline: { letterSpacing: '0.08em', fontWeight: 600 },
  },
  components: {
    MuiButton: {
      defaultProps: { disableElevation: true },
    },
    MuiPaper: {
      defaultProps: { elevation: 0 },
      styleOverrides: { outlined: { borderColor: 'var(--mui-palette-divider)' } },
    },
    MuiTextField: {
      defaultProps: { fullWidth: true },
    },
    MuiTableCell: {
      styleOverrides: {
        head: { fontWeight: 620, whiteSpace: 'nowrap' },
        root: { fontVariantNumeric: 'tabular-nums' },
      },
    },
    MuiChip: {
      styleOverrides: { root: { fontWeight: 600 } },
    },
    MuiLink: {
      defaultProps: { underline: 'hover' },
    },
    MuiDialog: {
      defaultProps: { fullWidth: true, maxWidth: 'sm' },
    },
  },
});
