import Stack from '@mui/material/Stack';
import type { SxProps, Theme } from '@mui/material/styles';
import BugReportOutlinedIcon from '@mui/icons-material/BugReportOutlined';
import type { FindingCounts } from '../api/types';
import { OkBadge } from './SeverityBadge';
import { severityLabel, severityTone } from './severity';
import { ToneBadge, type BadgeSize } from './ToneBadge';

export interface FindingSummaryProps {
  findings: FindingCounts;
  /**
   * Highest advisory severity, when known (repo/branch summaries don't carry it). Colors the
   * vulnerable badge and adds "highest critical" for screen readers; defaults to the critical tone.
   */
  highestSeverity?: string | null;
  size?: BadgeSize;
  sx?: SxProps<Theme>;
}

/**
 * Vulnerable and end-of-life counts as compact badges. Zero findings shows an explicit
 * "No findings" badge. Vulnerable comes first: it's the more urgent finding.
 */
export function FindingSummary({ findings, highestSeverity, size = 'sm', sx }: FindingSummaryProps) {
  if (findings.vulnerable === 0 && findings.eol === 0) {
    return <OkBadge size={size} sx={sx} />;
  }
  const iconSize = size === 'sm' ? 14 : 16;
  const vulnTone = highestSeverity ? severityTone(highestSeverity) : 'critical';
  return (
    <Stack direction="row" spacing={0.75} useFlexGap sx={[{ flexWrap: 'wrap', alignItems: 'center' }, ...(Array.isArray(sx) ? sx : [sx])]}>
      {findings.vulnerable > 0 ? (
        <ToneBadge
          tone={vulnTone === 'unrated' ? 'critical' : vulnTone}
          size={size}
          icon={<BugReportOutlinedIcon aria-hidden sx={{ fontSize: iconSize, ml: -0.25 }} />}
          label={`${findings.vulnerable} vulnerable${highestSeverity ? `, highest ${severityLabel(highestSeverity).toLowerCase()}` : ''}`}
        />
      ) : null}
      {findings.eol > 0 ? <ToneBadge tone="eol" size={size} label={`${findings.eol} end of life`} /> : null}
    </Stack>
  );
}
