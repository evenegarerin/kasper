import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import CheckIcon from '@mui/icons-material/Check';
import type { TechnologyNode } from '../../api/types';
import { EolChip, VulnerableChip } from '../../components/Findings';
import { highestSeverity, isEol, isVulnerable } from './technology';

/** Findings for one technology, as text plus color. */
export function TechnologyStatus({ node }: { node: TechnologyNode }) {
  const vulnerable = isVulnerable(node);
  const eol = isEol(node);
  if (!vulnerable && !eol) {
    return (
      <Stack direction="row" spacing={0.5} sx={{ alignItems: 'center', color: 'text.secondary' }}>
        <CheckIcon fontSize="small" />
        <Typography variant="body2" component="span">
          No findings
        </Typography>
      </Stack>
    );
  }
  return (
    <Stack direction="row" spacing={1} useFlexGap sx={{ flexWrap: 'wrap' }}>
      {vulnerable ? <VulnerableChip count={node.advisories.length} severity={highestSeverity(node.advisories)} /> : null}
      {eol ? <EolChip /> : null}
    </Stack>
  );
}
