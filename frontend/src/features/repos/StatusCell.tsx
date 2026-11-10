import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import CheckIcon from '@mui/icons-material/Check';
import type { TechnologyNode } from '../../api/types';
import { EolBadge, SeverityBadge } from '../../components/SeverityBadge';
import { highestSeverity, isEol, isVulnerable } from './technology';
import { useTranslation } from 'react-i18next';

/**
 * Findings for one technology: the highest advisory severity with the advisory count, and an
 * end-of-life badge. Clean rows stay quiet (muted text) so findings stand out in long tables.
 */
export function TechnologyStatus({ node }: { node: TechnologyNode }) {
  const { t } = useTranslation();
  const vulnerable = isVulnerable(node);
  const eol = isEol(node);
  if (!vulnerable && !eol) {
    return (
      <Stack direction="row" spacing={0.5} sx={{ alignItems: 'center', color: 'text.secondary' }}>
        <CheckIcon sx={{ fontSize: 16 }} aria-hidden />
        <Typography variant="body2" component="span">
          {t('common.findings.none')}
        </Typography>
      </Stack>
    );
  }
  return (
    <Stack direction="row" spacing={0.75} useFlexGap sx={{ flexWrap: 'wrap', alignItems: 'center' }}>
      {vulnerable ? <SeverityBadge severity={highestSeverity(node.advisories)} count={node.advisories.length} /> : null}
      {eol ? <EolBadge /> : null}
    </Stack>
  );
}
