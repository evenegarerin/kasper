import Box from '@mui/material/Box';
import Typography from '@mui/material/Typography';

/** The Kasper mark: the favicon (lamp-yellow K on an ink tile) next to the name. */
export function Wordmark({ size = 22 }: { size?: number }) {
  return (
    <Box component="span" sx={{ display: 'inline-flex', alignItems: 'center', gap: 1 }}>
      <Box
        component="img"
        src="/favicon.svg"
        alt=""
        aria-hidden="true"
        sx={{ width: size + 4, height: size + 4, flexShrink: 0, display: 'block' }}
      />
      <Typography component="span" sx={{ fontWeight: 760, fontSize: size, letterSpacing: '-0.03em', lineHeight: 1 }}>
        Kasper
      </Typography>
    </Box>
  );
}
