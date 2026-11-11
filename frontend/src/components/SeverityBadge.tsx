import type { SxProps, Theme } from '@mui/material/styles';
import { severityLabel, severityTone } from './severity';
import { ToneBadge, type BadgeEmphasis, type BadgeSize } from './ToneBadge';
import { useTranslation } from 'react-i18next';

export interface SeverityBadgeProps {
  severity: string | null | undefined;
  size?: BadgeSize;
  count?: number;
  emphasis?: BadgeEmphasis;
  sx?: SxProps<Theme>;
}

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
  label?: string;
  size?: BadgeSize;
  emphasis?: BadgeEmphasis;
  sx?: SxProps<Theme>;
}

export function EolBadge({ label, size = 'sm', emphasis = 'soft', sx }: EolBadgeProps) {
  const { t } = useTranslation();
  return <ToneBadge tone="eol" label={label ?? t('common.findings.endOfLife')} size={size} emphasis={emphasis} sx={sx} />;
}

export function OkBadge({ label, size = 'sm', sx }: { label?: string; size?: BadgeSize; sx?: SxProps<Theme> }) {
  const { t } = useTranslation();
  return <ToneBadge tone="ok" label={label ?? t('common.findings.none')} size={size} emphasis="outline" sx={sx} />;
}
