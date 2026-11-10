import type { ReactNode } from 'react';
import { Link as RouterLink } from 'react-router';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Link from '@mui/material/Link';
import Paper from '@mui/material/Paper';
import Stack from '@mui/material/Stack';
import Tooltip from '@mui/material/Tooltip';
import Typography from '@mui/material/Typography';
import BugReportOutlinedIcon from '@mui/icons-material/BugReportOutlined';
import CallSplitOutlinedIcon from '@mui/icons-material/CallSplitOutlined';
import ChevronRightIcon from '@mui/icons-material/ChevronRight';
import FolderCopyOutlinedIcon from '@mui/icons-material/FolderCopyOutlined';
import KeyOutlinedIcon from '@mui/icons-material/KeyOutlined';
import MenuBookOutlinedIcon from '@mui/icons-material/MenuBookOutlined';
import ReportGmailerrorredOutlinedIcon from '@mui/icons-material/ReportGmailerrorredOutlined';
import ScheduleOutlinedIcon from '@mui/icons-material/ScheduleOutlined';
import SourceOutlinedIcon from '@mui/icons-material/SourceOutlined';
import { useRepos } from '../../api/queries';
import type { RepoSummary } from '../../api/types';
import { EmptyState } from '../../components/EmptyState';
import { FindingSummary } from '../../components/FindingSummary';
import { IconTile } from '../../components/IconTile';
import { formatDateTime, formatRelative } from '../../components/format';
import { PageHeader } from '../../components/PageHeader';
import { QueryError } from '../../components/QueryState';
import { CardsSkeleton, TableSkeleton } from '../../components/Skeletons';
import { StatCard } from '../../components/StatCard';
import { ToneIcon } from '../../components/ToneBadge';
import { fonts } from '../../theme/theme';
import { enter } from './motion';
import { Trans, useTranslation } from 'react-i18next';

/** Column layout shared by the list header and rows (md and up). Below md, rows stack. */
const ROW_COLUMNS = {
  md: 'minmax(0, 2.6fr) minmax(0, 1.2fr) 104px 128px minmax(0, 1.7fr) 20px',
} as const;

function NoRepos() {
  const { t } = useTranslation();
  return (
    <EmptyState
      icon={<SourceOutlinedIcon />}
      title={t('repos.dashboard.empty.title')}
      description={
        <Trans
          i18nKey="repos.dashboard.empty.body"
          values={{ file: '.git/hooks/pre-push' }}
          components={{ code: <Box component="code" sx={{ fontFamily: fonts.mono, fontSize: '0.9em' }} /> }}
        />
      }
      actions={
        <>
          <Button component={RouterLink} to="/app/settings" variant="contained" startIcon={<KeyOutlinedIcon />}>
            {t('repos.dashboard.empty.createToken')}
          </Button>
          <Button component={RouterLink} to="/#setup" variant="outlined" startIcon={<MenuBookOutlinedIcon />}>
            {t('repos.dashboard.empty.setup')}
          </Button>
        </>
      }
    />
  );
}

function Stats({ repos }: { repos: RepoSummary[] }) {
  const { t } = useTranslation();
  const withFindings = repos.filter((r) => r.findings.vulnerable > 0 || r.findings.eol > 0).length;
  const vulnerable = repos.reduce((sum, r) => sum + r.findings.vulnerable, 0);
  const eol = repos.reduce((sum, r) => sum + r.findings.eol, 0);
  const branches = repos.reduce((sum, r) => sum + r.branchCount, 0);
  const of = t('repos.dashboard.stats.ofRepos', { count: repos.length });

  return (
    <Box
      component="ul"
      aria-label={t('repos.dashboard.stats.label')}
      sx={{ listStyle: 'none', m: 0, p: 0, display: 'grid', gap: 2, gridTemplateColumns: { xs: 'repeat(2, minmax(0, 1fr))', md: 'repeat(4, minmax(0, 1fr))' } }}
    >
      {[
        <StatCard
          key="repos"
          label={t('repos.dashboard.stats.repos')}
          value={repos.length}
          hint={t('repos.dashboard.stats.branchesWatched', { count: branches })}
          icon={<FolderCopyOutlinedIcon />}
          tone="lamp"
        />,
        <StatCard
          key="with"
          label={t('repos.dashboard.stats.withFindings')}
          value={withFindings}
          hint={of}
          icon={withFindings > 0 ? <ReportGmailerrorredOutlinedIcon /> : <ToneIcon tone="ok" />}
          tone={withFindings > 0 ? 'neutral' : 'ok'}
        />,
        <StatCard
          key="vuln"
          label={t('repos.dashboard.stats.vulnerable')}
          value={vulnerable}
          hint={t('repos.dashboard.stats.allBranches')}
          icon={<BugReportOutlinedIcon />}
          tone={vulnerable > 0 ? 'critical' : 'neutral'}
        />,
        <StatCard
          key="eol"
          label={t('repos.dashboard.stats.endOfLife')}
          value={eol}
          hint={t('repos.dashboard.stats.allBranches')}
          icon={<ToneIcon tone="eol" />}
          tone={eol > 0 ? 'eol' : 'neutral'}
        />,
      ].map((card, i) => (
        <Box component="li" key={card.key} sx={{ minWidth: 0, ...enter(i) }}>
          {card}
        </Box>
      ))}
    </Box>
  );
}

function MetaItem({ icon, children, label }: { icon: ReactNode; children: ReactNode; label?: string }) {
  return (
    <Stack
      direction="row"
      spacing={0.75}
      sx={{ alignItems: 'center', minWidth: 0, color: 'text.secondary', '& > svg': { fontSize: 16, flexShrink: 0 } }}
      title={label}
    >
      {icon}
      <Typography variant="body2" component="span" noWrap sx={{ color: 'inherit', minWidth: 0 }}>
        {children}
      </Typography>
    </Stack>
  );
}

function RepoRow({ repo, index }: { repo: RepoSummary; index: number }) {
  const { t } = useTranslation();
  const to = `/app/repos/${encodeURIComponent(String(repo.id))}`;
  return (
    <Box
      component="li"
      sx={{
        position: 'relative',
        display: 'grid',
        gridTemplateColumns: { xs: 'minmax(0, 1fr) 20px', md: ROW_COLUMNS.md },
        gridTemplateAreas: {
          xs: '"repo chevron" "meta meta" "findings findings"',
          md: '"repo branch count scan findings chevron"',
        },
        columnGap: { xs: 1.5, md: 2 },
        rowGap: 1.25,
        alignItems: 'center',
        px: { xs: 2, sm: 2.5 },
        py: { xs: 2, md: 1.75 },
        borderTop: 1,
        borderColor: 'divider',
        transition: 'background-color 150ms ease-out',
        '&:first-of-type': { borderTop: 0 },
        '&:hover': { bgcolor: 'action.hover' },
        '&:hover .repo-chevron': { transform: 'translateX(3px)', color: 'text.primary' },
        '&:focus-within': { bgcolor: 'action.hover' },
        ...enter(index),
      }}
    >
      <Stack direction="row" spacing={1.5} sx={{ gridArea: 'repo', alignItems: 'center', minWidth: 0 }}>
        <IconTile size={36} iconSize={20}>
          <SourceOutlinedIcon />
        </IconTile>
        <Box sx={{ minWidth: 0 }}>
          <Link
            component={RouterLink}
            to={to}
            color="text.primary"
            underline="none"
            sx={{
              fontWeight: 650,
              fontSize: 15.5,
              display: 'block',
              overflow: 'hidden',
              textOverflow: 'ellipsis',
              whiteSpace: 'nowrap',
              // Stretched link: the whole row is the click target, the link stays the only tab stop.
              '&::after': { content: '""', position: 'absolute', inset: 0, borderRadius: 'inherit' },
              '&:hover': { textDecoration: 'underline' },
              '&:focus-visible': { outline: 'none' },
              '&:focus-visible::after': { outline: '2px solid', outlineColor: 'primary.main', outlineOffset: -2, borderRadius: 1 },
            }}
          >
            {repo.displayName}
          </Link>
          <Typography variant="body2" color="text.secondary" noWrap title={repo.remoteUrl} sx={{ fontFamily: fonts.mono, fontSize: 12.5 }}>
            {repo.remoteUrl}
          </Typography>
        </Box>
      </Stack>

      {/* Below md the three meta columns collapse into one wrapping row. */}
      <Stack
        direction="row"
        useFlexGap
        sx={{ gridArea: 'meta', display: { xs: 'flex', md: 'contents' }, gap: 2, flexWrap: 'wrap', minWidth: 0, pl: { xs: 6.5, md: 0 } }}
      >
        <Box sx={{ gridArea: { md: 'branch' }, minWidth: 0 }}>
          <MetaItem icon={<CallSplitOutlinedIcon />} label={t('repos.dashboard.list.defaultBranch')}>
            <Box component="span" sx={{ fontFamily: fonts.mono, fontSize: 13, color: 'text.primary' }}>
              {repo.defaultBranch ?? '—'}
            </Box>
          </MetaItem>
        </Box>
        <Box sx={{ gridArea: { md: 'count' }, minWidth: 0 }}>
          <MetaItem icon={null}>
            {t('repos.dashboard.list.branchCount', { count: repo.branchCount })}
          </MetaItem>
        </Box>
        <Box sx={{ gridArea: { md: 'scan' }, minWidth: 0, position: 'relative', zIndex: 1, width: 'fit-content' }}>
          <Tooltip title={t('repos.dashboard.list.lastScanAt', { date: formatDateTime(repo.lastScanAt) })}>
            <span>
              <MetaItem icon={<ScheduleOutlinedIcon />}>{formatRelative(repo.lastScanAt)}</MetaItem>
            </span>
          </Tooltip>
        </Box>
      </Stack>

      <Box sx={{ gridArea: 'findings', minWidth: 0, pl: { xs: 6.5, md: 0 } }}>
        <FindingSummary findings={repo.findings} />
      </Box>

      <ChevronRightIcon
        className="repo-chevron"
        aria-hidden
        sx={{ gridArea: 'chevron', color: 'text.secondary', fontSize: 20, transition: 'transform 150ms ease-out, color 150ms ease-out' }}
      />
    </Box>
  );
}

function RepoList({ repos }: { repos: RepoSummary[] }) {
  const { t } = useTranslation();
  return (
    <Paper variant="outlined" sx={{ overflow: 'hidden' }}>
      <Box
        aria-hidden
        sx={{
          display: { xs: 'none', md: 'grid' },
          gridTemplateColumns: ROW_COLUMNS.md,
          columnGap: 2,
          px: 2.5,
          py: 1.25,
          bgcolor: 'background.subtle',
          borderBottom: 1,
          borderColor: 'divider',
          '& > span': { fontSize: '0.8125rem', fontWeight: 650, color: 'text.secondary', whiteSpace: 'nowrap' },
        }}
      >
        <span>{t('repos.dashboard.list.repository')}</span>
        <span>{t('repos.dashboard.list.defaultBranch')}</span>
        <span>{t('repos.dashboard.list.branches')}</span>
        <span>{t('repos.dashboard.list.lastScan')}</span>
        <span>{t('repos.dashboard.list.findings')}</span>
        <span />
      </Box>
      <Box component="ul" aria-label={t('repos.dashboard.list.label')} sx={{ listStyle: 'none', m: 0, p: 0 }}>
        {repos.map((repo, i) => (
          <RepoRow key={repo.id} repo={repo} index={i} />
        ))}
      </Box>
    </Paper>
  );
}

export default function DashboardPage() {
  const { t } = useTranslation();
  const repos = useRepos();

  return (
    <Stack spacing={3}>
      <PageHeader
        title={t('repos.dashboard.title')}
        subtitle={t('repos.dashboard.subtitle')}
        actions={
          <Button component={RouterLink} to="/#setup" variant="outlined" startIcon={<MenuBookOutlinedIcon />}>
            {t('repos.dashboard.setupGuide')}
          </Button>
        }
      />

      {repos.isPending ? (
        <>
          <CardsSkeleton count={4} label={t('repos.dashboard.loadingSummary')} />
          <TableSkeleton rows={3} columns={5} label={t('repos.dashboard.loadingRepos')} />
        </>
      ) : repos.isError ? (
        <QueryError error={repos.error} what={t('repos.dashboard.what')} onRetry={() => void repos.refetch()} />
      ) : repos.data.length === 0 ? (
        <NoRepos />
      ) : (
        <>
          <Stats repos={repos.data} />
          <RepoList repos={repos.data} />
        </>
      )}
    </Stack>
  );
}
