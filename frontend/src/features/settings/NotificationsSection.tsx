import { useId, useState, type ComponentType } from 'react';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Box from '@mui/material/Box';
import FormControl from '@mui/material/FormControl';
import FormControlLabel from '@mui/material/FormControlLabel';
import FormLabel from '@mui/material/FormLabel';
import MenuItem from '@mui/material/MenuItem';
import Radio from '@mui/material/Radio';
import RadioGroup from '@mui/material/RadioGroup';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import type { SvgIconProps } from '@mui/material/SvgIcon';
import BoltOutlinedIcon from '@mui/icons-material/BoltOutlined';
import NotificationsNoneOutlinedIcon from '@mui/icons-material/NotificationsNoneOutlined';
import NotificationsOffOutlinedIcon from '@mui/icons-material/NotificationsOffOutlined';
import ReportGmailerrorredOutlinedIcon from '@mui/icons-material/ReportGmailerrorredOutlined';
import TodayOutlinedIcon from '@mui/icons-material/TodayOutlined';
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
import { ToneBadge } from '../../components/ToneBadge';
import { fonts } from '../../theme/theme';
import { SettingsSection } from './SettingsSection';

const USE_DEFAULT = '__default__';

// Mirrors backend ScanReportService / AlertService: alerts for newly published advisories and
// end-of-life transitions go out immediately (or into the digest) for every mode except OFF.
// Notices about new hook versions go out in every mode, OFF included.
const MODE_DESCRIPTIONS: Record<NotificationMode, string> = {
  EVERY_SCAN: 'A report after every scanned push, even when nothing was found, plus alerts for new vulnerabilities and end-of-life dates.',
  FINDINGS_ONLY: 'A report when a push has findings that differ from the last report, plus alerts for new vulnerabilities and end-of-life dates.',
  DAILY_DIGEST: 'One email a day that collects changed scan results and new alerts.',
  OFF: 'No scan reports or alerts. Findings still show up in Kasper. Notices about new hook versions are still sent.',
};

const MODE_ICONS: Record<NotificationMode, ComponentType<SvgIconProps>> = {
  EVERY_SCAN: BoltOutlinedIcon,
  FINDINGS_ONLY: ReportGmailerrorredOutlinedIcon,
  DAILY_DIGEST: TodayOutlinedIcon,
  OFF: NotificationsOffOutlinedIcon,
};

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
  const groupId = useId();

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
    <Box>
      <Box sx={{ p: { xs: 2, sm: 2.5 } }}>
        <FormControl component="fieldset" sx={{ width: '100%' }}>
          <FormLabel component="legend" id={`${groupId}-label`} sx={{ fontWeight: 650, color: 'text.primary', mb: 1.25, '&.Mui-focused': { color: 'text.primary' } }}>
            Default for all repositories
          </FormLabel>
          <RadioGroup
            aria-labelledby={`${groupId}-label`}
            value={draft.defaultMode}
            onChange={(e) => setDraft((d) => ({ ...d, defaultMode: e.target.value as NotificationMode }))}
            sx={{ display: 'grid', gap: 1.25, gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, minmax(0, 1fr))' } }}
          >
            {NOTIFICATION_MODES.map((m) => {
              const selected = draft.defaultMode === m;
              const Icon = MODE_ICONS[m];
              return (
                <FormControlLabel
                  key={m}
                  value={m}
                  control={<Radio size="small" sx={{ mt: -0.5 }} />}
                  labelPlacement="start"
                  label={
                    <Stack direction="row" spacing={1.25} sx={{ alignItems: 'flex-start', minWidth: 0 }}>
                      <Icon aria-hidden sx={{ fontSize: 20, mt: 0.125, color: selected ? 'text.primary' : 'text.secondary' }} />
                      <Box sx={{ minWidth: 0 }}>
                        <Typography component="span" sx={{ display: 'block', fontWeight: 650, fontSize: 14.5 }}>
                          {NOTIFICATION_MODE_LABELS[m]}
                        </Typography>
                        <Typography component="span" variant="body2" color="text.secondary" sx={{ display: 'block', mt: 0.25 }}>
                          {MODE_DESCRIPTIONS[m]}
                        </Typography>
                      </Box>
                    </Stack>
                  }
                  sx={{
                    m: 0,
                    p: 1.5,
                    pr: 0.75,
                    alignItems: 'flex-start',
                    justifyContent: 'space-between',
                    gap: 1,
                    border: 1,
                    borderRadius: 2.5,
                    borderColor: selected ? 'primary.main' : 'divider',
                    bgcolor: selected ? 'background.subtle' : 'background.paper',
                    boxShadow: selected ? '0 0 0 1px var(--mui-palette-primary-main)' : 'none',
                    transition: 'border-color 150ms ease-out, background-color 150ms ease-out, box-shadow 150ms ease-out',
                    '&:hover': { borderColor: selected ? 'primary.main' : 'dividerStrong' },
                    '& .MuiFormControlLabel-label': { flex: 1, minWidth: 0 },
                    '&:has(.Mui-focusVisible)': { outline: '2px solid', outlineColor: 'primary.main', outlineOffset: 2 },
                  }}
                />
              );
            })}
          </RadioGroup>
        </FormControl>
      </Box>

      <Box component="section" aria-labelledby={`${groupId}-overrides`} sx={{ borderTop: 1, borderColor: 'divider' }}>
        <Box sx={{ px: { xs: 2, sm: 2.5 }, pt: 2, pb: 1.5 }}>
          <Typography id={`${groupId}-overrides`} variant="subtitle1" component="h3" sx={{ fontWeight: 650 }}>
            Per-repository overrides
          </Typography>
          <Typography variant="body2" color="text.secondary">
            Repositories left on Default follow the setting above.
          </Typography>
        </Box>
        {repos.length === 0 ? (
          <Typography variant="body2" color="text.secondary" sx={{ px: { xs: 2, sm: 2.5 }, pb: 2.5 }}>
            Per-repository overrides appear here once you have scanned repositories.
          </Typography>
        ) : (
          <Box component="ul" aria-label="Notification overrides per repository" sx={{ listStyle: 'none', m: 0, p: 0 }}>
            {repos.map((repo) => {
              const value = overrideFor(repo.id);
              const overridden = value !== USE_DEFAULT;
              return (
                <Box
                  component="li"
                  key={repo.id}
                  sx={{
                    display: 'grid',
                    gridTemplateColumns: { xs: '1fr', sm: 'minmax(0, 1fr) 340px' },
                    gap: { xs: 1.25, sm: 2 },
                    alignItems: 'center',
                    px: { xs: 2, sm: 2.5 },
                    py: 1.5,
                    borderTop: 1,
                    borderColor: 'divider',
                  }}
                >
                  <Box sx={{ minWidth: 0 }}>
                    <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
                      <Typography variant="body2" sx={{ fontWeight: 650 }} noWrap>
                        {repo.displayName}
                      </Typography>
                      {overridden ? <ToneBadge tone="low" icon={false} emphasis="outline" label="Custom" /> : null}
                    </Stack>
                    <Typography variant="caption" color="text.secondary" noWrap component="p" title={repo.remoteUrl} sx={{ fontFamily: fonts.mono }}>
                      {repo.remoteUrl}
                    </Typography>
                  </Box>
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
                </Box>
              );
            })}
          </Box>
        )}
      </Box>

      <Box sx={{ px: { xs: 2, sm: 2.5 }, py: 2, borderTop: 1, borderColor: 'divider', bgcolor: 'background.subtle' }}>
        {update.error ? (
          <Alert severity="error" sx={{ mb: 1.5 }}>
            {errorMessage(update.error, 'Could not save the settings.')}
          </Alert>
        ) : null}
        <Stack direction="row" useFlexGap sx={{ alignItems: 'center', gap: 1.5, flexWrap: 'wrap' }}>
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
          <Typography variant="body2" color="text.secondary" role="status" sx={{ display: 'inline-flex', alignItems: 'center', gap: 0.75 }}>
            {dirty ? (
              <>
                <Box component="span" aria-hidden sx={{ width: 8, height: 8, borderRadius: '50%', bgcolor: 'lamp.main' }} />
                Unsaved changes
              </>
            ) : (
              ''
            )}
          </Typography>
        </Stack>
      </Box>
    </Box>
  );
}

export function NotificationsSection() {
  const settings = useNotificationSettings();
  const repos = useRepos();

  return (
    <SettingsSection
      id="notifications"
      title="Notifications"
      icon={<NotificationsNoneOutlinedIcon />}
      disablePadding
      description="When Kasper emails you about scans and newly found vulnerabilities or end-of-life dates."
    >
      {settings.isPending || repos.isPending ? (
        <Stack spacing={1.25} sx={{ p: { xs: 2, sm: 2.5 } }} role="status" aria-label="Loading notification settings">
          <Skeleton variant="text" width={200} />
          <Skeleton variant="rounded" height={72} />
          <Skeleton variant="rounded" height={72} />
        </Stack>
      ) : settings.isError ? (
        <Box sx={{ p: 2 }}>
          <QueryError error={settings.error} what="notification settings" onRetry={() => void settings.refetch()} />
        </Box>
      ) : repos.isError ? (
        <Box sx={{ p: 2 }}>
          <QueryError error={repos.error} what="repositories" onRetry={() => void repos.refetch()} />
        </Box>
      ) : (
        <NotificationsForm saved={settings.data} repos={repos.data} />
      )}
    </SettingsSection>
  );
}
