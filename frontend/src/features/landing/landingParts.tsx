import type { ReactNode } from 'react';
import Box from '@mui/material/Box';
import Typography from '@mui/material/Typography';
import type { SxProps, Theme } from '@mui/material/styles';
import { radius } from '../../theme/theme';

/** A square icon holder: subtle surface, hairline border. `accent` fills it with the lamp color. */
export function IconTile({ children, size = 44, accent = false, sx }: { children: ReactNode; size?: number; accent?: boolean; sx?: SxProps<Theme> }) {
  return (
    <Box
      aria-hidden="true"
      sx={[
        {
          width: size,
          height: size,
          flexShrink: 0,
          display: 'grid',
          placeItems: 'center',
          borderRadius: `${radius.lg}px`,
          border: 1,
          borderColor: 'divider',
          bgcolor: 'background.subtle',
          color: 'text.primary',
          '& svg': { fontSize: size * 0.5 },
        },
        accent && { bgcolor: 'lamp.main', borderColor: 'lamp.dark', color: 'lamp.contrastText' },
        ...(Array.isArray(sx) ? sx : [sx]),
      ]}
    >
      {children}
    </Box>
  );
}

interface SectionIntroProps {
  id: string;
  eyebrow?: string;
  title: ReactNode;
  lead?: ReactNode;
  maxWidth?: number;
  align?: 'left' | 'center';
}

/** Eyebrow + display2 heading + lead paragraph, shared by the landing sections. */
export function SectionIntro({ id, eyebrow, title, lead, maxWidth = 680, align = 'left' }: SectionIntroProps) {
  return (
    <Box sx={{ maxWidth, mx: align === 'center' ? 'auto' : 0, textAlign: align, mb: { xs: 5, md: 7 } }}>
      {eyebrow ? (
        <Typography variant="eyebrow" sx={{ color: 'text.secondary', display: 'block', mb: 1.5 }}>
          {eyebrow}
        </Typography>
      ) : null}
      <Typography id={id} variant="display2" sx={{ textWrap: 'balance' }}>
        {title}
      </Typography>
      {lead ? (
        <Typography sx={{ mt: 2.5, fontSize: { xs: 17, md: 18 }, lineHeight: 1.6, color: 'text.secondary', textWrap: 'pretty' }}>
          {lead}
        </Typography>
      ) : null}
    </Box>
  );
}
