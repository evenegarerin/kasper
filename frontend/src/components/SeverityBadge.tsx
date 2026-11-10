import type { SxProps, Theme } from '@mui/material/styles';
import { severityLabel, severityTone } from './severity';
import { ToneBadge, type BadgeEmphasis, type BadgeSize } from './ToneBadge';
import { useTranslation } from 'react-i18next';

export interface SeverityBadgeProps {
  /** Advisory severity: CRITICAL | HIGH | MODERATE | LOW | null (null or unknown shows "Unrated"). */
  severity: string | null | undefined;
  size?: BadgeSize;
  /** Optional advisory count shown after the label ("Critical | 3"). */
  count?: number;
  /** Defaults to solid for critical (an extra non-color cue) and soft for everything else. */
  emphasis?: BadgeEmphasis;
  sx?: SxProps<Theme>;
}

/** Severity as icon + label + color. Critical is filled so it stands apart even in grayscale. */
export function SeverityBadge({ severity, size = 'sm', count, emphasis, sx }: SeverityBadgeProps) {
  const { t } = useTranslation();
  const tone = severityTone(severity);
  return (
    <ToneBadge
      tone={tone}
      label={severityLabel(severity)}
      size={size}
      emphasis={emphasis ?? (tone === 'critical' ? 'solid' : 'soft')}
      count={count}
      countLabel={count === undefined ? undefined : t('common.findings.advisory', { count })}
      sx={sx}
    />
  );
}

export interface EolBadgeProps {
  /** Defaults to "End of life"; e.g. "End of life since 12 Apr 2024". */
  label?: string;
  size?: BadgeSize;
  emphasis?: BadgeEmphasis;
  sx?: SxProps<Theme>;
}

/** End of life: its own plum tone and an hourglass, so it never reads as a severity level. */
export function EolBadge({ label, size = 'sm', emphasis = 'soft', sx }: EolBadgeProps) {
  const { t } = useTranslation();
  return <ToneBadge tone="eol" label={label ?? t('common.findings.endOfLife')} size={size} emphasis={emphasis} sx={sx} />;
}

/** Explicit "nothing found" state, so absence is readable. */
export function OkBadge({ label, size = 'sm', sx }: { label?: string; size?: BadgeSize; sx?: SxProps<Theme> }) {
  const { t } = useTranslation();
  return <ToneBadge tone="ok" label={label ?? t('common.findings.none')} size={size} emphasis="outline" sx={sx} />;
}
