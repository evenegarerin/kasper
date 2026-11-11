import type { ReactNode } from 'react';
import Box from '@mui/material/Box';
import Paper from '@mui/material/Paper';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import type { SxProps, Theme } from '@mui/material/styles';
import TrendingDownIcon from '@mui/icons-material/TrendingDown';
import TrendingFlatIcon from '@mui/icons-material/TrendingFlat';
import TrendingUpIcon from '@mui/icons-material/TrendingUp';
import { neutralTile, type ToneName } from '../theme/theme';

export type StatTone = 'neutral' | 'lamp' | ToneName;

export interface StatDelta {
  /** Visible text, e.g. "+2 since last scan". */
  label: string;
  trend: 'up' | 'down' | 'flat';
  /** Whether the change is good news. Decides the color, not the arrow. Default neutral. */
  sentiment?: 'positive' | 'negative' | 'neutral';
}

export interface StatCardProps {
  label: string;
  value: ReactNode;
  /** Small muted line under the value, e.g. "across 4 repositories". */
  hint?: ReactNode;
  delta?: StatDelta;
  icon?: ReactNode;
  /** Colors the icon tile (and the value, for status tones). Default neutral. */
  tone?: StatTone;
  /**
   * `number` (default) for counts. `word` for short text values such as "Critical": the value
   * shrinks on phones so it stays on one line in a two-column grid.
   */
  valueKind?: 'number' | 'word';
  loading?: boolean;
  sx?: SxProps<Theme>;
}

function toneColors(tone: StatTone): { tile: SxProps<Theme>; value: string } {
  if (tone === 'neutral') return { tile: neutralTile, value: 'text.primary' };
  if (tone === 'lamp') return { tile: { bgcolor: 'lamp.main', color: 'lamp.contrastText' }, value: 'text.primary' };
  return { tile: { bgcolor: `tone.${tone}.bg`, color: `tone.${tone}.fg` }, value: `tone.${tone}.fg` };
}

const DELTA_ICON = { up: TrendingUpIcon, down: TrendingDownIcon, flat: TrendingFlatIcon };

/**
 * One number with its label. Use only for real counts from the API (no invented stats).
 * Status tones color the value too, but the label always says what it is.
 */
export function StatCard({ label, value, hint, delta, icon, tone = 'neutral', valueKind = 'number', loading = false, sx }: StatCardProps) {
  const colors = toneColors(tone);
  const DeltaIcon = delta ? DELTA_ICON[delta.trend] : null;
  const deltaColor = delta?.sentiment === 'positive' ? 'tone.ok.fg' : delta?.sentiment === 'negative' ? 'tone.critical.fg' : 'text.secondary';
  return (
    <Paper variant="outlined" sx={[{ p: 2.25, minWidth: 0, height: '100%' }, ...(Array.isArray(sx) ? sx : [sx])]}>
      <Stack direction="row" spacing={1.5} sx={{ alignItems: 'flex-start', justifyContent: 'space-between' }}>
        <Typography variant="body2" sx={{ color: 'text.secondary', fontWeight: 600 }}>
          {label}
        </Typography>
        {icon ? (
          <Box
            aria-hidden
            sx={[{ display: 'inline-grid', placeItems: 'center', width: 32, height: 32, borderRadius: 2, flexShrink: 0, mt: -0.5, '& svg': { fontSize: 18 } }, ...(Array.isArray(colors.tile) ? colors.tile : [colors.tile])]}
          >
            {icon}
          </Box>
        ) : null}
      </Stack>
      {loading ? (
        <Skeleton variant="text" width="45%" sx={{ fontSize: '2rem' }} />
      ) : (
        <Typography
          component="p"
          sx={{
            fontSize: valueKind === 'word' ? { xs: '1.375rem', sm: '2rem' } : '2rem',
            overflowWrap: 'anywhere',
            fontWeight: 720, letterSpacing: '-0.03em', lineHeight: 1.15, mt: 0.5, color: colors.value, fontVariantNumeric: 'tabular-nums',
          }}
        >
          {value}
        </Typography>
      )}
      {delta || hint ? (
        <Stack direction="row" spacing={1} useFlexGap sx={{ mt: 0.75, alignItems: 'center', flexWrap: 'wrap' }}>
          {delta && DeltaIcon ? (
            <Stack direction="row" spacing={0.5} sx={{ alignItems: 'center', color: deltaColor }}>
              <DeltaIcon sx={{ fontSize: 16 }} aria-hidden />
              <Typography variant="body2" component="span" sx={{ fontWeight: 620, color: 'inherit' }}>
                {delta.label}
              </Typography>
            </Stack>
          ) : null}
          {hint ? (
            <Typography variant="body2" component="span" color="text.secondary">
              {hint}
            </Typography>
          ) : null}
        </Stack>
      ) : null}
    </Paper>
  );
}
