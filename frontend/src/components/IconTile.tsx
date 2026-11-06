import type { ReactNode } from 'react';
import Box from '@mui/material/Box';
import type { SxProps, Theme } from '@mui/material/styles';
import { radius, type ToneName } from '../theme/theme';

export interface IconTileProps {
  /** One icon, usually an MUI SvgIcon. */
  children: ReactNode;
  /** Edge length in px. Default 40. */
  size?: number;
  /** Icon size in px. Default about 55% of `size`. */
  iconSize?: number;
  /** Status tone from `theme.palette.tone`. Omit for the neutral tile (subtle surface, hairline border, secondary ink). */
  tone?: ToneName;
  /** Fill the tile with the lamp color. Reserved for the one highlighted item in a set. */
  accent?: boolean;
  /**
   * Default true: the tile is hidden from assistive tech. Pass false when the icon carries its own
   * label (e.g. `<KindIcon labelled />`).
   */
  decorative?: boolean;
  sx?: SxProps<Theme>;
}

/** An icon in a rounded square. Used for row leading icons, step cards and status heroes. */
export function IconTile({ children, size = 40, iconSize, tone, accent = false, decorative = true, sx }: IconTileProps) {
  return (
    <Box
      aria-hidden={decorative ? true : undefined}
      sx={[
        {
          display: 'inline-grid',
          placeItems: 'center',
          width: size,
          height: size,
          flexShrink: 0,
          borderRadius: `${radius.lg}px`,
          border: 1,
          borderColor: 'divider',
          bgcolor: 'background.subtle',
          color: 'text.secondary',
          '& svg': { fontSize: iconSize ?? Math.round(size * 0.55) },
        },
        tone ? { bgcolor: `tone.${tone}.bg`, borderColor: `tone.${tone}.border`, color: `tone.${tone}.fg` } : false,
        accent ? { bgcolor: 'lamp.main', borderColor: 'lamp.dark', color: 'lamp.contrastText' } : false,
        ...(Array.isArray(sx) ? sx : [sx]),
      ]}
    >
      {children}
    </Box>
  );
}
