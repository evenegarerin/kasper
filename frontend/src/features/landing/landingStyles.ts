import { keyframes, type Theme } from '@mui/material/styles';

/** Height of the sticky landing header; sections use it as their scroll margin. */
export const HEADER_HEIGHT = 68;

/** Entrance motion for the hero. Turned off globally by `prefers-reduced-motion` (CssBaseline). */
export const rise = keyframes`
  from { opacity: 0; transform: translateY(12px); }
  to { opacity: 1; transform: none; }
`;

export const riseIn = (delayMs: number) => ({
  animation: `${rise} 560ms cubic-bezier(0.2, 0.7, 0.2, 1) both`,
  animationDelay: `${delayMs}ms`,
});

/**
 * A faint ink grid that fades out toward the edges. Light lines on dark panels, dark lines on paper.
 * Apply to an absolutely positioned, aria-hidden box.
 */
export const gridBackdrop = (theme: Theme) => ({
  backgroundImage:
    'linear-gradient(to right, rgb(14 23 38 / 0.055) 1px, transparent 1px), linear-gradient(to bottom, rgb(14 23 38 / 0.055) 1px, transparent 1px)',
  backgroundSize: '48px 48px',
  maskImage: 'radial-gradient(ellipse 70% 60% at 50% 40%, #000 30%, transparent 75%)',
  ...theme.applyStyles('dark', {
    backgroundImage:
      'linear-gradient(to right, rgb(231 234 240 / 0.045) 1px, transparent 1px), linear-gradient(to bottom, rgb(231 234 240 / 0.045) 1px, transparent 1px)',
  }),
});
