import { keyframes } from '@mui/material/styles';

const fadeUp = keyframes`
  from { opacity: 0; transform: translateY(6px); }
  to { opacity: 1; transform: none; }
`;

/**
 * Subtle entrance for list items and cards, staggered by index (capped so long lists don't lag).
 * CssBaseline turns animations off under `prefers-reduced-motion`.
 */
export function enter(index = 0) {
  return {
    animation: `${fadeUp} 220ms ease-out both`,
    animationDelay: `${Math.min(index, 8) * 35}ms`,
  } as const;
}
