import Chip from '@mui/material/Chip';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import BugReportOutlinedIcon from '@mui/icons-material/BugReportOutlined';
import EventBusyOutlinedIcon from '@mui/icons-material/EventBusyOutlined';
import CheckCircleOutlineIcon from '@mui/icons-material/CheckCircleOutlined';
import ReportOutlinedIcon from '@mui/icons-material/ReportOutlined';
import type { FindingCounts } from '../api/types';
import { severityRank } from '../features/repos/technology';

type ChipColor = 'error' | 'warning' | 'info' | 'default';

function severityColor(severity: string | null): ChipColor {
  const rank = severityRank(severity);
  if (rank >= 3) return 'error';
  if (rank === 2) return 'warning';
  if (rank === 1) return 'info';
  return 'default';
}

/** Severity is always shown as text, color is only a second cue. */
export function SeverityChip({ severity }: { severity: string | null }) {
  const label = severity ? severity.charAt(0) + severity.slice(1).toLowerCase() : 'Unrated';
  return (
    <Chip
      size="small"
      label={label}
      color={severityColor(severity)}
      variant={severityRank(severity) >= 3 ? 'filled' : 'outlined'}
      icon={<ReportOutlinedIcon />}
    />
  );
}

export function VulnerableChip({ count, severity }: { count: number; severity?: string | null }) {
  const sev = severity ? `, highest ${severity.toLowerCase()}` : '';
  return (
    <Chip
      size="small"
      color="error"
      variant="outlined"
      icon={<BugReportOutlinedIcon />}
      label={`${count} ${count === 1 ? 'advisory' : 'advisories'}${sev}`}
    />
  );
}

export function EolChip({ label = 'End of life' }: { label?: string }) {
  return <Chip size="small" color="warning" variant="outlined" icon={<EventBusyOutlinedIcon />} label={label} />;
}

/** Counts for a repo or branch. Zero findings is shown explicitly so the absence is readable. */
export function FindingCountChips({ findings, size = 'small' }: { findings: FindingCounts; size?: 'small' | 'medium' }) {
  if (findings.vulnerable === 0 && findings.eol === 0) {
    return (
      <Stack direction="row" spacing={0.75} sx={{ alignItems: 'center', color: 'success.main' }}>
        <CheckCircleOutlineIcon fontSize="small" />
        <Typography variant="body2" component="span">
          No findings
        </Typography>
      </Stack>
    );
  }
  return (
    <Stack direction="row" spacing={1} useFlexGap sx={{ flexWrap: 'wrap' }}>
      {findings.vulnerable > 0 ? (
        <Chip
          size={size}
          color="error"
          icon={<BugReportOutlinedIcon />}
          label={`${findings.vulnerable} vulnerable`}
        />
      ) : null}
      {findings.eol > 0 ? (
        <Chip size={size} color="warning" icon={<EventBusyOutlinedIcon />} label={`${findings.eol} end of life`} />
      ) : null}
    </Stack>
  );
}
