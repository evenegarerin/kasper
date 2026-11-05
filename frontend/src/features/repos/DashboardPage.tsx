import { Link as RouterLink } from 'react-router';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Link from '@mui/material/Link';
import Paper from '@mui/material/Paper';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import Table from '@mui/material/Table';
import TableBody from '@mui/material/TableBody';
import TableCell from '@mui/material/TableCell';
import TableContainer from '@mui/material/TableContainer';
import TableHead from '@mui/material/TableHead';
import TableRow from '@mui/material/TableRow';
import Tooltip from '@mui/material/Tooltip';
import Typography from '@mui/material/Typography';
import { useRepos } from '../../api/queries';
import type { RepoSummary } from '../../api/types';
import { FindingCountChips } from '../../components/Findings';
import { formatDateTime, formatRelative } from '../../components/format';
import { QueryError } from '../../components/QueryState';
import { fonts } from '../../theme/theme';

function EmptyState() {
  return (
    <Paper variant="outlined" sx={{ p: { xs: 3, md: 5 } }}>
      <Typography variant="h5" component="h2" gutterBottom>
        No repositories yet
      </Typography>
      <Typography color="text.secondary" sx={{ mb: 3, maxWidth: 560 }}>
        Repositories appear here after the first push with the Kasper hook installed. Create a token, configure git, and
        add the hook to <code>.git/hooks/pre-push</code>.
      </Typography>
      <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
        <Button component={RouterLink} to="/app/settings" variant="contained">
          Create a token
        </Button>
        <Button component={RouterLink} to="/#setup">
          Show setup steps
        </Button>
      </Stack>
    </Paper>
  );
}

function RepoRow({ repo }: { repo: RepoSummary }) {
  return (
    <TableRow hover>
      <TableCell sx={{ maxWidth: 420 }}>
        <Link component={RouterLink} to={`/app/repos/${encodeURIComponent(String(repo.id))}`} sx={{ fontWeight: 650, fontSize: 15 }}>
          {repo.displayName}
        </Link>
        <Typography
          variant="body2"
          color="text.secondary"
          noWrap
          title={repo.remoteUrl}
          sx={{ fontFamily: fonts.mono, fontSize: 12.5 }}
        >
          {repo.remoteUrl}
        </Typography>
      </TableCell>
      <TableCell sx={{ fontFamily: fonts.mono, fontSize: 13 }}>{repo.defaultBranch ?? '—'}</TableCell>
      <TableCell align="right">{repo.branchCount}</TableCell>
      <TableCell>
        <Tooltip title={formatDateTime(repo.lastScanAt)}>
          <span>{formatRelative(repo.lastScanAt)}</span>
        </Tooltip>
      </TableCell>
      <TableCell>
        <FindingCountChips findings={repo.findings} />
      </TableCell>
    </TableRow>
  );
}

export default function DashboardPage() {
  const repos = useRepos();

  return (
    <Stack spacing={3}>
      <Box>
        <Typography variant="h4" component="h1">
          Repositories
        </Typography>
        <Typography color="text.secondary">
          Every repository you’ve pushed with the Kasper hook installed.
        </Typography>
      </Box>

      {repos.isPending ? (
        <Stack spacing={1} aria-label="Loading repositories">
          {[0, 1, 2].map((i) => (
            <Skeleton key={i} variant="rounded" height={64} />
          ))}
        </Stack>
      ) : repos.isError ? (
        <QueryError error={repos.error} what="repositories" onRetry={() => void repos.refetch()} />
      ) : repos.data.length === 0 ? (
        <EmptyState />
      ) : (
        <TableContainer component={Paper} variant="outlined">
          <Table aria-label="Repositories">
            <TableHead>
              <TableRow>
                <TableCell>Repository</TableCell>
                <TableCell>Default branch</TableCell>
                <TableCell align="right">Branches</TableCell>
                <TableCell>Last scan</TableCell>
                <TableCell>Findings</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {repos.data.map((repo) => (
                <RepoRow key={repo.id} repo={repo} />
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}
    </Stack>
  );
}
