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
import { formatDateTime, formatRelative } from '../../components/format';
import { PageHeader } from '../../components/PageHeader';
import { QueryError } from '../../components/QueryState';
import { CardsSkeleton, TableSkeleton } from '../../components/Skeletons';
import { StatCard } from '../../components/StatCard';
import { ToneIcon } from '../../components/ToneBadge';
import { fonts } from '../../theme/theme';
import { enter } from './motion';

/** Column layout shared by the list header and rows (md and up). Below md, rows stack. */
const ROW_COLUMNS = {
  md: 'minmax(0, 2.6fr) minmax(0, 1.2fr) 104px 128px minmax(0, 1.7fr) 20px',
} as const;

function NoRepos() {
  return (
    <EmptyState
      icon={<SourceOutlinedIcon />}
      title="No repositories yet"
      description={
        <>
          Repositories appear here after the first push with the Kasper hook installed. Create a token, configure git,
          and add the hook to{' '}
          <Box component="code" sx={{ fontFamily: fonts.mono, fontSize: '0.9em' }}>
            .git/hooks/pre-push
          </Box>
          .
        </>
      }
      actions={
        <>
          <Button component={RouterLink} to="/app/settings" variant="contained" startIcon={<KeyOutlinedIcon />}>
            Create a token
          </Button>
          <Button component={RouterLink} to="/#setup" variant="outlined" startIcon={<MenuBookOutlinedIcon />}>
            Show setup steps
          </Button>
        </>
      }
    />
  );
}

function Stats({ repos }: { repos: RepoSummary[] }) {
  const withFindings = repos.filter((r) => r.findings.vulnerable > 0 || r.findings.eol > 0).length;
  const vulnerable = repos.reduce((sum, r) => sum + r.findings.vulnerable, 0);
  const eol = repos.reduce((sum, r) => sum + r.findings.eol, 0);
  const branches = repos.reduce((sum, r) => sum + r.branchCount, 0);
  const of = `of ${repos.length} ${repos.length === 1 ? 'repository' : 'repositories'}`;

  return (
    <Box
      component="ul"
      aria-label="Summary"
      sx={{ listStyle: 'none', m: 0, p: 0, display: 'grid', gap: 2, gridTemplateColumns: { xs: 'repeat(2, minmax(0, 1fr))', md: 'repeat(4, minmax(0, 1fr))' } }}
    >
      {[
        <StatCard
          key="repos"
          label="Repositories"
          value={repos.length}
          hint={`${branches} ${branches === 1 ? 'branch' : 'branches'} watched`}
          icon={<FolderCopyOutlinedIcon />}
          tone="lamp"
        />,
        <StatCard
          key="with"
          label="With findings"
          value={withFindings}
          hint={of}
          icon={withFindings > 0 ? <ReportGmailerrorredOutlinedIcon /> : <ToneIcon tone="ok" />}
          tone={withFindings > 0 ? 'neutral' : 'ok'}
        />,
        <StatCard
          key="vuln"
          label="Vulnerable"
          value={vulnerable}
          hint="technologies, all branches"
          icon={<BugReportOutlinedIcon />}
          tone={vulnerable > 0 ? 'critical' : 'neutral'}
        />,
        <StatCard
          key="eol"
          label="End of life"
          value={eol}
          hint="technologies, all branches"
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
        <Box
          aria-hidden
          sx={{
            display: 'inline-grid',
            placeItems: 'center',
            width: 36,
            height: 36,
            flexShrink: 0,
            borderRadius: 2,
            bgcolor: 'background.subtle',
            border: 1,
            borderColor: 'divider',
            color: 'text.secondary',
            '& svg': { fontSize: 20 },
          }}
        >
          <SourceOutlinedIcon />
        </Box>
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
          <MetaItem icon={<CallSplitOutlinedIcon />} label="Default branch">
            <Box component="span" sx={{ fontFamily: fonts.mono, fontSize: 13, color: 'text.primary' }}>
              {repo.defaultBranch ?? '—'}
            </Box>
          </MetaItem>
        </Box>
        <Box sx={{ gridArea: { md: 'count' }, minWidth: 0 }}>
          <MetaItem icon={null}>
            {repo.branchCount} {repo.branchCount === 1 ? 'branch' : 'branches'}
          </MetaItem>
        </Box>
        <Box sx={{ gridArea: { md: 'scan' }, minWidth: 0, position: 'relative', zIndex: 1, width: 'fit-content' }}>
          <Tooltip title={`Last scan ${formatDateTime(repo.lastScanAt)}`}>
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
        <span>Repository</span>
        <span>Default branch</span>
        <span>Branches</span>
        <span>Last scan</span>
        <span>Findings</span>
        <span />
      </Box>
      <Box component="ul" aria-label="Repositories" sx={{ listStyle: 'none', m: 0, p: 0 }}>
        {repos.map((repo, i) => (
          <RepoRow key={repo.id} repo={repo} index={i} />
        ))}
      </Box>
    </Paper>
  );
}

export default function DashboardPage() {
  const repos = useRepos();

  return (
    <Stack spacing={3}>
      <PageHeader
        title="Repositories"
        subtitle="Every repository you’ve pushed with the Kasper hook installed."
        actions={
          <Button component={RouterLink} to="/#setup" variant="outlined" startIcon={<MenuBookOutlinedIcon />}>
            Setup guide
          </Button>
        }
      />

      {repos.isPending ? (
        <>
          <CardsSkeleton count={4} label="Loading summary" />
          <TableSkeleton rows={3} columns={5} label="Loading repositories" />
        </>
      ) : repos.isError ? (
        <QueryError error={repos.error} what="repositories" onRetry={() => void repos.refetch()} />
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
