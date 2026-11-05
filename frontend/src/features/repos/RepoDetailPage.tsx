import { useState } from 'react';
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
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutlined';
import { isApiError } from '../../api/client';
import { useDeleteBranch, useDeleteRepo, useRepo, useTechnologies } from '../../api/queries';
import type { Branch, RepoDetail } from '../../api/types';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { errorMessage } from '../../components/errors';
import { FindingCountChips } from '../../components/Findings';
import { formatDateTime, formatRelative } from '../../components/format';
import { useNotify } from '../../components/notifyContext';
import { QueryError } from '../../components/QueryState';
import { fonts } from '../../theme/theme';
import { DependencyTree } from './DependencyTree';
import { NodeDetailsDrawer } from './NodeDetailsDrawer';
import { selectBranch } from './selectBranch';
import { TechnologyTable } from './TechnologyTable';
import type { TableFilters } from './technology';

type View = 'table' | 'tree';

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

function BranchActions({
  repo,
  branch,
  onBranchRemoved,
}: {
  repo: RepoDetail;
  branch: Branch | undefined;
  onBranchRemoved: () => void;
}) {
  const [confirm, setConfirm] = useState<'branch' | 'repo' | null>(null);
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
      <Stack direction="row" spacing={1}>
        {branch ? (
          <Button color="error" variant="outlined" startIcon={<DeleteOutlineIcon />} onClick={() => setConfirm('branch')}>
            Remove branch
          </Button>
        ) : null}
        <Button color="error" startIcon={<DeleteOutlineIcon />} onClick={() => setConfirm('repo')}>
          Remove repository
        </Button>
      </Stack>

      <ConfirmDialog
        open={confirm === 'branch'}
        title={`Remove branch ${branch?.name ?? ''}?`}
        confirmLabel="Remove branch"
        pending={deleteBranch.isPending}
        error={deleteBranch.error ? errorMessage(deleteBranch.error) : null}
        onClose={close}
        onConfirm={() => {
          if (!branch) return;
          deleteBranch.mutate(branch.id, {
            onSuccess: () => {
              setConfirm(null);
              notify(`Removed branch ${branch.name}. Kasper no longer watches it.`);
              onBranchRemoved();
            },
          });
        }}
      >
        Kasper deletes this branch’s technology list and stops sending alerts for it. The next push from this branch
        adds it again.
      </ConfirmDialog>

      <ConfirmDialog
        open={confirm === 'repo'}
        title={`Remove ${repo.displayName}?`}
        confirmLabel="Remove repository"
        pending={deleteRepo.isPending}
        error={deleteRepo.error ? errorMessage(deleteRepo.error) : null}
        onClose={close}
        onConfirm={() =>
          deleteRepo.mutate(repo.id, {
            onSuccess: () => {
              notify(`Removed ${repo.displayName}.`);
              navigate('/app', { replace: true });
            },
          })
        }
      >
        All {repo.branches.length} {repo.branches.length === 1 ? 'branch' : 'branches'} and their technology lists are
        deleted, and alerts stop. If the hook is still installed, the next push adds the repository again.
      </ConfirmDialog>
    </>
  );
}

function BranchContent({ repo, branch }: { repo: RepoDetail; branch: Branch }) {
  const { view, nodeId, filters, patch } = useDetailParams();
  const technologies = useTechnologies(repo.id, branch.id);

  return (
    <Stack spacing={2.5}>
      <Stack direction={{ xs: 'column', sm: 'row' }} spacing={{ xs: 1, sm: 3 }} useFlexGap sx={{ alignItems: { sm: 'center' }, flexWrap: 'wrap' }}>
        <FindingCountChips findings={branch.findings} size="medium" />
        <Typography variant="body2" color="text.secondary">
          Last commit <Box component="code" sx={{ fontFamily: fonts.mono }}>{branch.lastCommit ?? '—'}</Box>
        </Typography>
        <Typography variant="body2" color="text.secondary" title={formatDateTime(branch.lastScanAt)}>
          Scanned {formatRelative(branch.lastScanAt, 'never')}
        </Typography>
      </Stack>

      <Box sx={{ borderBottom: 1, borderColor: 'divider' }}>
        <Tabs value={view} onChange={(_e, v: View) => patch({ view: v === 'table' ? null : v })} aria-label="Technology views">
          <Tab label="Technologies" value="table" id="tab-table" aria-controls="panel-table" />
          <Tab label="Dependency tree" value="tree" id="tab-tree" aria-controls="panel-tree" />
        </Tabs>
      </Box>

      <Box role="tabpanel" id={`panel-${view}`} aria-labelledby={`tab-${view}`}>
        {technologies.isPending ? (
          <Stack spacing={1} aria-label="Loading technologies">
            <Skeleton variant="rounded" height={40} />
            {[0, 1, 2, 3, 4, 5].map((i) => (
              <Skeleton key={i} variant="rounded" height={36} />
            ))}
          </Stack>
        ) : technologies.isError ? (
          <QueryError error={technologies.error} what="technologies" onRetry={() => void technologies.refetch()} />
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

      <NodeDetailsDrawer
        graph={technologies.data}
        nodeId={nodeId}
        onClose={() => patch({ node: null })}
        onSelect={(id) => patch({ node: String(id) })}
      />
    </Stack>
  );
}

export default function RepoDetailPage() {
  const { repoId = '' } = useParams();
  const repo = useRepo(repoId);
  const { params, patch } = useDetailParams();

  if (repo.isPending) {
    return (
      <Stack spacing={2} aria-label="Loading repository">
        <Skeleton variant="text" width={320} height={48} />
        <Skeleton variant="rounded" height={56} />
        <Skeleton variant="rounded" height={320} />
      </Stack>
    );
  }

  if (repo.isError) {
    if (isApiError(repo.error, 404)) {
      return (
        <Paper variant="outlined" sx={{ p: 4 }}>
          <Typography variant="h5" component="h1" gutterBottom>
            Repository not found
          </Typography>
          <Typography color="text.secondary" sx={{ mb: 2 }}>
            It may have been removed.
          </Typography>
          <Button component={RouterLink} to="/app" variant="contained">
            Back to repositories
          </Button>
        </Paper>
      );
    }
    return <QueryError error={repo.error} what="the repository" onRetry={() => void repo.refetch()} />;
  }

  const data = repo.data;
  const branch = selectBranch(data, params.get('branch'));

  return (
    <Stack spacing={3}>
      <Breadcrumbs aria-label="Breadcrumb">
        <Link component={RouterLink} to="/app" color="text.secondary">
          Repositories
        </Link>
        <Typography color="text.primary">{data.displayName}</Typography>
      </Breadcrumbs>

      <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} sx={{ justifyContent: 'space-between', alignItems: { md: 'flex-end' } }}>
        <Box sx={{ minWidth: 0 }}>
          <Typography variant="h4" component="h1" sx={{ wordBreak: 'break-word' }}>
            {data.displayName}
          </Typography>
          <Typography color="text.secondary" sx={{ fontFamily: fonts.mono, fontSize: 13, wordBreak: 'break-all' }}>
            {data.remoteUrl}
          </Typography>
        </Box>
        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2} sx={{ alignItems: { sm: 'center' } }}>
          {data.branches.length > 0 && branch ? (
            <FormControl size="small" sx={{ minWidth: 240 }}>
              <InputLabel id="branch-select-label">Branch</InputLabel>
              <Select
                labelId="branch-select-label"
                label="Branch"
                value={String(branch.id)}
                onChange={(e) => patch({ branch: e.target.value, node: null }, false)}
              >
                {data.branches.map((b) => (
                  <MenuItem key={b.id} value={String(b.id)}>
                    <Box component="span" sx={{ fontFamily: fonts.mono, fontSize: 13.5 }}>
                      {b.name}
                    </Box>
                    {b.name === data.defaultBranch ? (
                      <Typography component="span" variant="caption" color="text.secondary" sx={{ ml: 1 }}>
                        default
                      </Typography>
                    ) : null}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          ) : null}
          <BranchActions repo={data} branch={branch} onBranchRemoved={() => patch({ branch: null, node: null })} />
        </Stack>
      </Stack>

      {branch ? (
        <BranchContent key={String(branch.id)} repo={data} branch={branch} />
      ) : (
        <Alert severity="info">
          No branches left for this repository. Push from a branch with the hook installed to scan it again, or remove the
          repository.
        </Alert>
      )}
    </Stack>
  );
}
