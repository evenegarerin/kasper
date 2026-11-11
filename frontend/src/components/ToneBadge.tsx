import type { ReactNode } from 'react';
import Box from '@mui/material/Box';
import type { SvgIconProps } from '@mui/material/SvgIcon';
import type { SxProps, Theme } from '@mui/material/styles';
import CheckCircleOutlineIcon from '@mui/icons-material/CheckCircleOutlined';
import ErrorOutlineRoundedIcon from '@mui/icons-material/ErrorOutlineRounded';
import HelpOutlineRoundedIcon from '@mui/icons-material/HelpOutlineRounded';
import HourglassBottomRoundedIcon from '@mui/icons-material/HourglassBottomRounded';
import InfoOutlinedIcon from '@mui/icons-material/InfoOutlined';
import ReportRoundedIcon from '@mui/icons-material/ReportRounded';
import WarningAmberRoundedIcon from '@mui/icons-material/WarningAmberRounded';
import type { ToneName } from '../theme/theme';
import { radius } from '../theme/theme';
import { visuallyHidden } from './a11y';

export type BadgeSize = 'sm' | 'md';
export type BadgeEmphasis = 'soft' | 'solid' | 'outline';

const TONE_ICONS: Record<ToneName, (props: SvgIconProps) => ReactNode> = {
  critical: (p) => <ReportRoundedIcon {...p} />,
  high: (p) => <WarningAmberRoundedIcon {...p} />,
  moderate: (p) => <ErrorOutlineRoundedIcon {...p} />,
  low: (p) => <InfoOutlinedIcon {...p} />,
  eol: (p) => <HourglassBottomRoundedIcon {...p} />,
  ok: (p) => <CheckCircleOutlineIcon {...p} />,
  unrated: (p) => <HelpOutlineRoundedIcon {...p} />,
};

export function ToneIcon({ tone, ...props }: { tone: ToneName } & SvgIconProps) {
  return TONE_ICONS[tone]({ 'aria-hidden': true, ...props });
}

const SIZES = {
  sm: { height: 22, fontSize: 12, icon: 14, px: 0.75, gap: 0.5 },
  md: { height: 26, fontSize: 13, icon: 16, px: 1, gap: 0.625 },
} as const;

export interface ToneBadgeProps {
  tone: ToneName;
  label: ReactNode;
  icon?: ReactNode | false;
  size?: BadgeSize;
  emphasis?: BadgeEmphasis;
  count?: number;
  countLabel?: string;
  sx?: SxProps<Theme>;
}

export function ToneBadge({ tone, label, icon, size = 'sm', emphasis = 'soft', count, countLabel, sx }: ToneBadgeProps) {
  const s = SIZES[size];
  const palette = `tone.${tone}`;
  const colors =
    emphasis === 'solid'
      ? { color: `${palette}.onSolid`, bgcolor: `${palette}.solid`, borderColor: `${palette}.solid` }
      : emphasis === 'outline'
        ? { color: `${palette}.fg`, bgcolor: 'transparent', borderColor: `${palette}.border` }
        : { color: `${palette}.fg`, bgcolor: `${palette}.bg`, borderColor: `${palette}.border` };

  return (
    <Box
      component="span"
      sx={[
        {
          position: 'relative',
          display: 'inline-flex',
          alignItems: 'center',
          gap: s.gap,
          height: s.height,
          px: s.px,
          border: 1,
          borderRadius: `${radius.md}px`,
          fontSize: s.fontSize,
          fontWeight: 650,
          lineHeight: 1,
          whiteSpace: 'nowrap',
          verticalAlign: 'middle',
          fontVariantNumeric: 'tabular-nums',
          flexShrink: 0,
          ...colors,
        },
        ...(Array.isArray(sx) ? sx : [sx]),
      ]}
    >
      {icon === false ? null : icon ?? <ToneIcon tone={tone} sx={{ fontSize: s.icon, ml: -0.25 }} />}
      <span>{label}</span>
      {count !== undefined ? (
        <>
          <Box
            component="span"
            aria-hidden="true"
            sx={{
              ml: 0.25,
              pl: s.gap,
              borderLeft: 1,
              borderColor: 'currentColor',
              lineHeight: `${s.fontSize + 2}px`,
            }}
          >
            {count}
          </Box>
          <Box component="span" sx={visuallyHidden}>
            {`, ${countLabel ?? count}`}
          </Box>
        </>
      ) : null}
    </Box>
  );
}
