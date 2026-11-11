import Box from '@mui/material/Box';
import type { SxProps, Theme } from '@mui/material/styles';
import { tokens } from '../theme/theme';
import { ecosystemMark } from './ecosystems';

export interface EcosystemBadgeProps {
  /** Raw ecosystem from the API: npm, maven, pypi, go, cargo/crates.io, docker, nodejs, java, … */
  ecosystem: string;
  size?: 'sm' | 'md';
  /** Show only the monogram (the label becomes its accessible name). */
  hideLabel?: boolean;
  sx?: SxProps<Theme>;
}

/** A small monogram square plus the ecosystem name. No brand logos. */
export function EcosystemBadge({ ecosystem, size = 'sm', hideLabel = false, sx }: EcosystemBadgeProps) {
  const mark = ecosystemMark(ecosystem);
  const box = size === 'sm' ? 20 : 24;
  return (
    <Box
      component="span"
      title={hideLabel ? mark.label : undefined}
      sx={[
        { display: 'inline-flex', alignItems: 'center', gap: 0.75, whiteSpace: 'nowrap', verticalAlign: 'middle', minWidth: 0 },
        ...(Array.isArray(sx) ? sx : [sx]),
      ]}
    >
      <Box
        component="span"
        aria-hidden={hideLabel ? undefined : true}
        role={hideLabel ? 'img' : undefined}
        aria-label={hideLabel ? mark.label : undefined}
        sx={(theme) => ({
          display: 'inline-grid',
          placeItems: 'center',
          width: box,
          height: box,
          flexShrink: 0,
          borderRadius: '5px',
          bgcolor: mark.hue,
          color: '#FFFFFF',
          fontSize: mark.monogram.length > 1 ? box * 0.5 : box * 0.6,
          fontWeight: 760,
          letterSpacing: '-0.02em',
          lineHeight: 1,
          boxShadow: 'inset 0 -1px 0 rgb(0 0 0 / 0.2), inset 0 0 0 1px rgb(255 255 255 / 0.12)',
          ...theme.applyStyles('dark', {
            bgcolor: mark.hueDark,
            color: tokens.night,
            boxShadow: 'inset 0 -1px 0 rgb(0 0 0 / 0.25)',
          }),
        })}
      >
        {mark.monogram}
      </Box>
      {hideLabel ? null : (
        <Box component="span" sx={{ fontSize: size === 'sm' ? 13 : 14, color: 'text.secondary', fontWeight: 520, overflow: 'hidden', textOverflow: 'ellipsis' }}>
          {mark.label}
        </Box>
      )}
    </Box>
  );
}
