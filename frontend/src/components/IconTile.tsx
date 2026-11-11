import type { ReactNode } from 'react';
import Box from '@mui/material/Box';
import type { SxProps, Theme } from '@mui/material/styles';
import { neutralTile, radius, type ToneName } from '../theme/theme';

export interface IconTileProps {
  children: ReactNode;
  size?: number;
  iconSize?: number;
  tone?: ToneName;
  accent?: boolean;
  decorative?: boolean;
  sx?: SxProps<Theme>;
}

export function IconTile({ children, size = 40, iconSize, tone, accent = false, decorative = true, sx }: IconTileProps) {
  return (
    <Box
      aria-hidden={decorative ? true : undefined}
      sx={[
        (theme) => ({
          display: 'inline-grid',
          placeItems: 'center',
          width: size,
          height: size,
          flexShrink: 0,
          borderRadius: `${radius.lg}px`,
          ...(tone || accent ? { border: 1 } : neutralTile(theme)),
          '& svg': { fontSize: iconSize ?? Math.round(size * 0.55) },
        }),
        tone ? { bgcolor: `tone.${tone}.bg`, borderColor: `tone.${tone}.border`, color: `tone.${tone}.fg` } : false,
        accent ? { bgcolor: 'lamp.main', borderColor: 'lamp.dark', color: 'lamp.contrastText' } : false,
        ...(Array.isArray(sx) ? sx : [sx]),
      ]}
    >
      {children}
    </Box>
  );
}
