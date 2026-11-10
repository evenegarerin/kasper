import { useState, type ReactNode } from 'react';
import { Link as RouterLink, useNavigate, useParams, useSearchParams } from 'react-router';
import Alert from '@mui/material/Alert';
import Box from '@mui/material/Box';
import Breadcrumbs from '@mui/material/Breadcrumbs';
import Button from '@mui/material/Button';
import FormControl from '@mui/material/FormControl';
import InputLabel from '@mui/material/InputLabel';
import Link from '@mui/material/Link';
import MenuItem from '@mui/material/MenuItem';
import Paper from '@mui/material/Paper';
import Select from '@mui/material/Select';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import Tab from '@mui/material/Tab';
import Tabs from '@mui/material/Tabs';
import Typography from '@mui/material/Typography';
import AccountTreeOutlinedIcon from '@mui/icons-material/AccountTreeOutlined';
import ArrowBackIcon from '@mui/icons-material/ArrowBack';
import BugReportOutlinedIcon from '@mui/icons-material/BugReportOutlined';
import CallSplitOutlinedIcon from '@mui/icons-material/CallSplitOutlined';
import CommitOutlinedIcon from '@mui/icons-material/CommitOutlined';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutlined';
import Inventory2OutlinedIcon from '@mui/icons-material/Inventory2Outlined';
import ScheduleOutlinedIcon from '@mui/icons-material/ScheduleOutlined';
import TableRowsOutlinedIcon from '@mui/icons-material/TableRowsOutlined';
import { isApiError } from '../../api/client';
import { useDeleteBranch, useDeleteRepo, useRepo, useTechnologies } from '../../api/queries';
import type { Branch, RepoDetail, TechnologyGraph } from '../../api/types';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { CopyButton } from '../../components/CopyButton';
import { errorMessage } from '../../components/errors';
import { formatDateTime, formatRelative } from '../../components/format';
import { useNotify } from '../../components/notifyContext';
import { BreakableUrl, PageHeader } from '../../components/PageHeader';
import { QueryError } from '../../components/QueryState';
import { severityLabel, severityTone } from '../../components/severity';
import { CardsSkeleton, TableSkeleton } from '../../components/Skeletons';
import { StatCard } from '../../components/StatCard';
import { ToneIcon } from '../../components/ToneBadge';
import { fonts } from '../../theme/theme';
import { DependencyTree } from './DependencyTree';
import { enter } from './motion';
import { NodeDetailsDrawer } from './NodeDetailsDrawer';
import { selectBranch } from './selectBranch';
import { TechnologyTable } from './TechnologyTable';
import { highestSeverity, type TableFilters } from './technology';
import { useTranslation } from 'react-i18next';
import type { TFunction } from 'i18next';

type View = 'table' | 'tree';
type Confirm = 'branch' | 'repo' | null;

function useDetailParams() {
  const [params, setParams] = useSearchParams();
  const view: View = params.get('view') === 'tree' ? 'tree' : 'table';
  const nodeParam = params.get('node');
  const nodeId = nodeParam !== null && /^-?\d+$/.test(nodeParam) ? Number(nodeParam) : null;
  const filters: TableFilters = {
    kind: params.get('kind') ?? '',
    onlyFindings: params.get('findings') === '1',
    query: params.get('q') ?? '',
  };

  const patch = (changes: Record<string, string | null>, replace = true) => {
    setParams(
      (prev) => {
        const next = new URLSearchParams(prev);
        for (const [key, value] of Object.entries(changes)) {
          if (value === null || value === '') next.delete(key);
          else next.set(key, value);
        }
        return next;
      },
      { replace },
    );
  };

  return { params, view, nodeId, filters, patch };
}

function RemoveDialogs({
  repo,
  branch,
  confirm,
  setConfirm,
  onBranchRemoved,
}: {
  repo: RepoDetail;
  branch: Branch | undefined;
  confirm: Confirm;
  setConfirm: (c: Confirm) => void;
  onBranchRemoved: () => void;
}) {
  const { t } = useTranslation();
  const deleteBranch = useDeleteBranch(repo.id);
  const deleteRepo = useDeleteRepo();
  const navigate = useNavigate();
  const notify = useNotify();

  const close = () => {
    setConfirm(null);
    deleteBranch.reset();
    deleteRepo.reset();
  };

  return (
    <>
      <ConfirmDialog
        open={confirm === 'branch'}
        title={t('repos.detail.removeBranch.title', { name: branch?.name ?? '' })}
        confirmLabel={t('repos.detail.removeBranch.confirm')}
        pending={deleteBranch.isPending}
        error={deleteBranch.error ? errorMessage(deleteBranch.error) : null}
        onClose={close}
        onConfirm={() => {
          if (!branch) return;
          deleteBranch.mutate(branch.id, {
            onSuccess: () => {
              setConfirm(null);
              notify(t('repos.detail.removeBranch.done', { name: branch.name }));
              onBranchRemoved();
            },
          });
        }}
      >
        {t('repos.detail.removeBranch.body')}
      </ConfirmDialog>

      <ConfirmDialog
        open={confirm === 'repo'}
        title={t('repos.detail.removeRepo.title', { name: repo.displayName })}
        confirmLabel={t('repos.detail.removeRepo.confirm')}
        pending={deleteRepo.isPending}
        error={deleteRepo.error ? errorMessage(deleteRepo.error) : null}
        onClose={close}
        onConfirm={() =>
          deleteRepo.mutate(repo.id, {
            onSuccess: () => {
              notify(t('repos.detail.removeRepo.done', { name: repo.displayName }));
              navigate('/app', { replace: true });
            },
          })
        }
      >
        {t('repos.detail.removeRepo.body', { count: repo.branches.length })}
      </ConfirmDialog>
    </>
  );
}

function MetaItem({ icon, label, children, title }: { icon: ReactNode; label: string; children: ReactNode; title?: string }) {
  return (
    <Stack direction="row" spacing={0.75} sx={{ alignItems: 'center', minWidth: 0, '& > svg': { fontSize: 17, color: 'text.secondary' } }} title={title}>
      {icon}
      <Typography variant="body2" component="span" color="text.secondary" sx={{ whiteSpace: 'nowrap' }}>
        {label}
      </Typography>
      <Typography variant="body2" component="span" sx={{ fontWeight: 600, minWidth: 0 }} noWrap>
        {children}
      </Typography>
    </Stack>
  );
}

/** Branch picker, branch metadata and the branch-level destructive action, in one tidy bar. */
function BranchBar({
  repo,
  branch,
  onBranchChange,
  onRemoveBranch,
}: {
  repo: RepoDetail;
  branch: Branch;
  onBranchChange: (branchId: string) => void;
  onRemoveBranch: () => void;
}) {
  const { t } = useTranslation();
  const commit = branch.lastCommit;
  return (
    <Paper
      variant="outlined"
      sx={{
        p: { xs: 2, sm: 2 },
        display: 'flex',
        flexWrap: 'wrap',
        alignItems: 'center',
        gap: { xs: 2, md: 3 },
      }}
    >
      <FormControl size="small" sx={{ flex: { xs: '1 1 100%', sm: '0 1 300px' }, minWidth: 0 }}>
        <InputLabel id="branch-select-label">{t('repos.detail.branch.label')}</InputLabel>
        <Select
          labelId="branch-select-label"
          label={t('repos.detail.branch.label')}
          value={String(branch.id)}
          onChange={(e) => onBranchChange(e.target.value)}
          startAdornment={<CallSplitOutlinedIcon aria-hidden sx={{ fontSize: 18, color: 'text.secondary', mr: 1 }} />}
          renderValue={() => (
            <Box component="span" sx={{ display: 'inline-flex', alignItems: 'center', gap: 1, minWidth: 0, maxWidth: '100%' }}>
              <Box component="span" sx={{ fontFamily: fonts.mono, fontSize: 13.5, overflow: 'hidden', textOverflow: 'ellipsis' }}>
                {branch.name}
              </Box>
              {branch.name === repo.defaultBranch ? <DefaultTag /> : null}
            </Box>
          )}
        >
          {repo.branches.map((b) => (
            <MenuItem key={b.id} value={String(b.id)} sx={{ justifyContent: 'space-between', gap: 2 }}>
              <Box component="span" sx={{ display: 'inline-flex', alignItems: 'center', gap: 1 }}>
                <Box component="span" sx={{ fontFamily: fonts.mono, fontSize: 13.5 }}>
                  {b.name}
                </Box>
                {b.name === repo.defaultBranch ? <DefaultTag /> : null}
              </Box>
              <Typography component="span" variant="caption" color="text.secondary">
                {formatRelative(b.lastScanAt, t('common.time.neverLower'))}
              </Typography>
            </MenuItem>
          ))}
        </Select>
      </FormControl>

      <Stack direction="row" useFlexGap sx={{ flex: '1 1 auto', flexWrap: 'wrap', gap: { xs: 1, sm: 3 }, columnGap: 3, minWidth: 0 }}>
        <MetaItem icon={<CommitOutlinedIcon />} label={t('repos.detail.branch.lastCommit')} title={commit ?? undefined}>
          <Box component="code" sx={{ fontFamily: fonts.mono, fontSize: 13, fontWeight: 500 }}>
            {commit ? commit.slice(0, 12) : '—'}
          </Box>
        </MetaItem>
        <MetaItem icon={<ScheduleOutlinedIcon />} label={t('repos.detail.branch.scanned')} title={formatDateTime(branch.lastScanAt)}>
          {formatRelative(branch.lastScanAt, t('common.time.neverLower'))}
        </MetaItem>
      </Stack>

      <Button
        color="error"
        variant="outlined"
        startIcon={<DeleteOutlineIcon />}
        onClick={onRemoveBranch}
        sx={{ ml: { sm: 'auto' }, flex: { xs: '1 1 100%', sm: '0 0 auto' } }}
      >
        {t('repos.detail.branch.remove')}
      </Button>
    </Paper>
  );
}

function DefaultTag() {
  const { t } = useTranslation();
  return (
    <Box
      component="span"
      sx={{
        fontSize: 11,
        fontWeight: 650,
        lineHeight: '18px',
        px: 0.75,
        borderRadius: 1,
        border: 1,
        borderColor: 'divider',
        color: 'text.secondary',
        bgcolor: 'background.subtle',
        whiteSpace: 'nowrap',
      }}
    >
      {t('repos.detail.branch.default')}
    </Box>
  );
}

function BranchStats({ branch, graph }: { branch: Branch; graph: TechnologyGraph | undefined }) {
  const { t } = useTranslation();
  const loading = graph === undefined;
  const nodes = graph?.nodes ?? [];
  const advisories = nodes.flatMap((n) => n.advisories);
  const highest = highestSeverity(advisories);
  const highestTone = severityTone(highest);
  const direct = nodes.filter((n) => n.direct).length;
  const { vulnerable, eol } = branch.findings;

  const cards = [
    <StatCard
      key="tech"
      label={t('repos.detail.stats.technologies')}
      value={nodes.length}
      loading={loading}
      hint={loading ? undefined : t('repos.detail.stats.direct', { n: direct })}
      icon={<Inventory2OutlinedIcon />}
    />,
    <StatCard
      key="vuln"
      label={t('repos.detail.stats.vulnerable')}
      value={vulnerable}
      hint={loading || advisories.length === 0 ? undefined : t('common.findings.advisory', { count: advisories.length })}
      icon={<BugReportOutlinedIcon />}
      tone={vulnerable > 0 ? (highestTone === 'unrated' ? 'critical' : highestTone) : 'neutral'}
    />,
    <StatCard
      key="highest"
      label={t('repos.detail.stats.highest')}
      value={advisories.length === 0 ? '—' : severityLabel(highest)}
      loading={loading}
      hint={loading ? undefined : advisories.length === 0 ? t('repos.detail.stats.noAdvisories') : t('repos.detail.stats.acrossAll')}
      icon={<ToneIcon tone={advisories.length === 0 ? 'ok' : highestTone} />}
      tone={advisories.length === 0 ? 'neutral' : highestTone}
      valueKind="word"
    />,
    <StatCard key="eol" label={t('repos.detail.stats.endOfLife')} value={eol} icon={<ToneIcon tone="eol" />} tone={eol > 0 ? 'eol' : 'neutral'} />,
  ];

  return (
    <Box
      component="ul"
      aria-label={t('repos.detail.stats.label')}
      sx={{ listStyle: 'none', m: 0, p: 0, display: 'grid', gap: 2, gridTemplateColumns: { xs: 'repeat(2, minmax(0, 1fr))', md: 'repeat(4, minmax(0, 1fr))' } }}
    >
      {cards.map((card, i) => (
        <Box component="li" key={card.key} sx={{ minWidth: 0, ...enter(i) }}>
          {card}
        </Box>
      ))}
    </Box>
  );
}

function BranchContent({ repo, branch }: { repo: RepoDetail; branch: Branch }) {
  const { t } = useTranslation();
  const { view, nodeId, filters, patch } = useDetailParams();
  const technologies = useTechnologies(repo.id, branch.id);

  return (
    <Stack spacing={3}>
      <BranchStats branch={branch} graph={technologies.data} />

      <Paper variant="outlined" sx={{ overflow: 'hidden' }}>
        <Box sx={{ borderBottom: 1, borderColor: 'divider', px: { xs: 2, sm: 2.5 } }}>
          <Tabs value={view} onChange={(_e, v: View) => patch({ view: v === 'table' ? null : v })} aria-label={t('repos.detail.tabs.label')}>
            <Tab
              label={t('repos.detail.tabs.table')}
              value="table"
              id="tab-table"
              aria-controls="panel-table"
              icon={<TableRowsOutlinedIcon sx={{ fontSize: 18 }} />}
              iconPosition="start"
              sx={{ gap: 0.5 }}
            />
            <Tab
              label={t('repos.detail.tabs.tree')}
              value="tree"
              id="tab-tree"
              aria-controls="panel-tree"
              icon={<AccountTreeOutlinedIcon sx={{ fontSize: 18 }} />}
              iconPosition="start"
              sx={{ gap: 0.5 }}
            />
          </Tabs>
        </Box>

        <Box role="tabpanel" id={`panel-${view}`} aria-labelledby={`tab-${view}`}>
          {technologies.isPending ? (
            <TableSkeleton rows={6} columns={4} label={t('repos.detail.loadingTechnologies')} bare />
          ) : technologies.isError ? (
            <Box sx={{ p: 2 }}>
              <QueryError error={technologies.error} what={t('repos.detail.whatTechnologies')} onRetry={() => void technologies.refetch()} />
            </Box>
          ) : view === 'table' ? (
            <TechnologyTable
              nodes={technologies.data.nodes}
              filters={filters}
              onFiltersChange={(next) =>
                patch({
                  ...(next.kind !== undefined ? { kind: next.kind } : {}),
                  ...(next.onlyFindings !== undefined ? { findings: next.onlyFindings ? '1' : null } : {}),
                  ...(next.query !== undefined ? { q: next.query } : {}),
                })
              }
              onSelect={(id) => patch({ node: String(id) }, false)}
            />
          ) : (
            <DependencyTree
              key={String(branch.id)}
              graph={technologies.data}
              selectedNodeId={nodeId}
              onSelect={(id) => patch({ node: String(id) }, false)}
            />
          )}
        </Box>
      </Paper>

      <NodeDetailsDrawer
        graph={technologies.data}
        nodeId={nodeId}
        onClose={() => patch({ node: null })}
        onSelect={(id) => patch({ node: String(id) })}
      />
    </Stack>
  );
}

const breadcrumbsFor = (t: TFunction, current?: string) => (
  <Breadcrumbs aria-label={t('repos.detail.breadcrumb')}>
    <Link component={RouterLink} to="/app" color="text.secondary" underline="hover">
      {t('repos.detail.repositories')}
    </Link>
    {current ? (
      <Typography color="text.primary" sx={{ fontSize: 'inherit', maxWidth: { xs: 220, sm: 480 } }} noWrap>
        {current}
      </Typography>
    ) : null}
  </Breadcrumbs>
);

export default function RepoDetailPage() {
  const { t } = useTranslation();
  const { repoId = '' } = useParams();
  const repo = useRepo(repoId);
  const { params, patch } = useDetailParams();
  const [confirm, setConfirm] = useState<Confirm>(null);

  if (repo.isPending) {
    return (
      <Stack spacing={3} role="status" aria-label={t('repos.detail.loading')}>
        <Box>
          <Skeleton variant="text" width={160} sx={{ fontSize: 14 }} />
          <Skeleton variant="text" width={320} sx={{ fontSize: 34 }} />
          <Skeleton variant="text" width={280} sx={{ fontSize: 14 }} />
        </Box>
        <Skeleton variant="rounded" height={72} />
        <CardsSkeleton count={4} label={t('repos.detail.loadingBranchSummary')} />
        <TableSkeleton rows={6} columns={4} label={t('repos.detail.loadingTechnologies')} />
      </Stack>
    );
  }

  if (repo.isError) {
    if (isApiError(repo.error, 404)) {
      return (
        <PageHeader
          breadcrumbs={breadcrumbsFor(t)}
          title={t('repos.detail.notFound.title')}
          subtitle={t('repos.detail.notFound.body')}
          actions={
            <Button component={RouterLink} to="/app" variant="contained" startIcon={<ArrowBackIcon />}>
              {t('repos.detail.notFound.back')}
            </Button>
          }
        />
      );
    }
    return <QueryError error={repo.error} what={t('repos.detail.what')} onRetry={() => void repo.refetch()} />;
  }

  const data = repo.data;
  const branch = selectBranch(data, params.get('branch'));
  const onBranchRemoved = () => patch({ branch: null, node: null });

  return (
    <Stack spacing={3}>
      <PageHeader
        breadcrumbs={breadcrumbsFor(t, data.displayName)}
        eyebrow={t('repos.detail.eyebrow')}
        title={data.displayName}
        subtitle={
          <Box component="span" sx={{ display: 'inline-flex', alignItems: 'center', gap: 0.5, maxWidth: '100%', minWidth: 0 }}>
            <Box component="span" sx={{ fontFamily: fonts.mono, fontSize: 13, minWidth: 0 }}>
              <BreakableUrl url={data.remoteUrl} />
            </Box>
            <CopyButton text={data.remoteUrl} label={t('repos.detail.copyRemote')} />
          </Box>
        }
        actions={
          <Button color="error" startIcon={<DeleteOutlineIcon />} onClick={() => setConfirm('repo')}>
            {t('repos.detail.removeRepoAction')}
          </Button>
        }
      />

      {branch ? (
        <>
          <BranchBar
            repo={data}
            branch={branch}
            onBranchChange={(id) => patch({ branch: id, node: null }, false)}
            onRemoveBranch={() => setConfirm('branch')}
          />
          <BranchContent key={String(branch.id)} repo={data} branch={branch} />
        </>
      ) : (
        <Alert severity="info">
          {t('repos.detail.noBranches')}
        </Alert>
      )}

      <RemoveDialogs repo={data} branch={branch} confirm={confirm} setConfirm={setConfirm} onBranchRemoved={onBranchRemoved} />
    </Stack>
  );
}
