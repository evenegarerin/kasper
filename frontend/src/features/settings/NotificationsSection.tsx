import { useState } from 'react';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import MenuItem from '@mui/material/MenuItem';
import Paper from '@mui/material/Paper';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import Table from '@mui/material/Table';
import TableBody from '@mui/material/TableBody';
import TableCell from '@mui/material/TableCell';
import TableContainer from '@mui/material/TableContainer';
import TableHead from '@mui/material/TableHead';
import TableRow from '@mui/material/TableRow';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import { useNotificationSettings, useRepos, useUpdateNotificationSettings } from '../../api/queries';
import {
  NOTIFICATION_MODE_LABELS,
  NOTIFICATION_MODES,
  type NotificationMode,
  type NotificationSettings,
  type RepoSummary,
} from '../../api/types';
import { errorMessage } from '../../components/errors';
import { useNotify } from '../../components/notifyContext';
import { QueryError } from '../../components/QueryState';
import { fonts } from '../../theme/theme';
import { SettingsSection } from './SettingsSection';

const USE_DEFAULT = '__default__';

function sameSettings(a: NotificationSettings, b: NotificationSettings): boolean {
  if (a.defaultMode !== b.defaultMode || a.repos.length !== b.repos.length) return false;
  const map = new Map(a.repos.map((r) => [String(r.repositoryId), r.mode]));
  return b.repos.every((r) => map.get(String(r.repositoryId)) === r.mode);
}

function NotificationsForm({ saved, repos }: { saved: NotificationSettings; repos: RepoSummary[] }) {
  const [draft, setDraft] = useState<NotificationSettings>(saved);
  const update = useUpdateNotificationSettings();
  const notify = useNotify();
  const dirty = !sameSettings(draft, saved);

  const overrideFor = (repoId: RepoSummary['id']) =>
    draft.repos.find((r) => String(r.repositoryId) === String(repoId))?.mode ?? USE_DEFAULT;

  const setOverride = (repo: RepoSummary, value: string) => {
    setDraft((d) => {
      const rest = d.repos.filter((r) => String(r.repositoryId) !== String(repo.id));
      return value === USE_DEFAULT ? { ...d, repos: rest } : { ...d, repos: [...rest, { repositoryId: repo.id, mode: value as NotificationMode }] };
    });
  };

  const save = () =>
    update.mutate(draft, {
      onSuccess: (result) => {
        setDraft(result);
        notify('Notification settings saved.');
      },
    });

  return (
    <Stack spacing={2.5}>
      <TextField
        select
        label="Default for all repositories"
        value={draft.defaultMode}
        onChange={(e) => setDraft((d) => ({ ...d, defaultMode: e.target.value as NotificationMode }))}
        sx={{ maxWidth: 360 }}
        size="small"
      >
        {NOTIFICATION_MODES.map((m) => (
          <MenuItem key={m} value={m}>
            {NOTIFICATION_MODE_LABELS[m]}
          </MenuItem>
        ))}
      </TextField>

      {repos.length === 0 ? (
        <Typography variant="body2" color="text.secondary">
          Per-repository overrides appear here once you have scanned repositories.
        </Typography>
      ) : (
        <TableContainer component={Paper} variant="outlined">
          <Table size="small" aria-label="Notification overrides per repository">
            <TableHead>
              <TableRow>
                <TableCell>Repository</TableCell>
                <TableCell sx={{ width: { sm: 320 } }}>Notifications</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {repos.map((repo) => {
                const value = overrideFor(repo.id);
                return (
                  <TableRow key={repo.id}>
                    <TableCell>
                      <Typography variant="body2" sx={{ fontWeight: 600 }}>
                        {repo.displayName}
                      </Typography>
                      <Typography variant="caption" color="text.secondary" sx={{ fontFamily: fonts.mono }}>
                        {repo.remoteUrl}
                      </Typography>
                    </TableCell>
                    <TableCell>
                      <TextField
                        select
                        size="small"
                        value={value}
                        onChange={(e) => setOverride(repo, e.target.value)}
                        slotProps={{ htmlInput: { 'aria-label': `Notifications for ${repo.displayName}` } }}
                      >
                        <MenuItem value={USE_DEFAULT}>Default ({NOTIFICATION_MODE_LABELS[draft.defaultMode]})</MenuItem>
                        {NOTIFICATION_MODES.map((m) => (
                          <MenuItem key={m} value={m}>
                            {NOTIFICATION_MODE_LABELS[m]}
                          </MenuItem>
                        ))}
                      </TextField>
                    </TableCell>
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      {update.error ? <Alert severity="error">{errorMessage(update.error, 'Could not save the settings.')}</Alert> : null}

      <Stack direction="row" spacing={1.5} sx={{ alignItems: 'center' }}>
        <Button
          variant="contained"
          onClick={save}
          disabled={!dirty || update.isPending}
          startIcon={update.isPending ? <CircularProgress size={16} color="inherit" /> : null}
        >
          Save notification settings
        </Button>
        {dirty ? (
          <Button onClick={() => setDraft(saved)} disabled={update.isPending}>
            Discard changes
          </Button>
        ) : null}
        <Typography variant="body2" color="text.secondary" role="status">
          {dirty ? 'Unsaved changes' : ''}
        </Typography>
      </Stack>
    </Stack>
  );
}

export function NotificationsSection() {
  const settings = useNotificationSettings();
  const repos = useRepos();

  return (
    <SettingsSection
      id="notifications"
      title="Notifications"
      description="When Kasper emails you about scans and newly found vulnerabilities or end-of-life dates."
    >
      {settings.isPending || repos.isPending ? (
        <Skeleton variant="rounded" height={180} />
      ) : settings.isError ? (
        <QueryError error={settings.error} what="notification settings" onRetry={() => void settings.refetch()} />
      ) : repos.isError ? (
        <QueryError error={repos.error} what="repositories" onRetry={() => void repos.refetch()} />
      ) : (
        <NotificationsForm saved={settings.data} repos={repos.data} />
      )}
    </SettingsSection>
  );
}
