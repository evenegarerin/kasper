import { keyframes } from '@mui/material/styles';

const fadeUp = keyframes`
  from { opacity: 0; transform: translateY(6px); }
  to { opacity: 1; transform: none; }
`;

export function enter(index = 0) {
  return {
    animation: `${fadeUp} 220ms ease-out both`,
    animationDelay: `${Math.min(index, 8) * 35}ms`,
  } as const;
}
