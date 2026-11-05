import Box from '@mui/material/Box';
import Typography from '@mui/material/Typography';
import { tokens } from '../theme/theme';

/** The Kasper mark: a lamp-yellow notch on the K, echoing the favicon. */
export function Wordmark({ size = 22 }: { size?: number }) {
  return (
    <Box component="span" sx={{ display: 'inline-flex', alignItems: 'center', gap: 1 }}>
      <Box
        component="svg"
        viewBox="0 0 32 32"
        aria-hidden="true"
        sx={{ width: size + 4, height: size + 4, flexShrink: 0 }}
      >
        <rect width="32" height="32" rx="6" fill={tokens.ink} />
        <path
          d="M9 7v18M9 16l9-9M12.5 12.5 23 25"
          stroke={tokens.lamp}
          strokeWidth="3.2"
          strokeLinecap="round"
          fill="none"
        />
      </Box>
      <Typography component="span" sx={{ fontWeight: 760, fontSize: size, letterSpacing: '-0.03em', lineHeight: 1 }}>
        Kasper
      </Typography>
    </Box>
  );
}
