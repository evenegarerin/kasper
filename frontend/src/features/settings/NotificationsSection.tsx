import { useId, useState } from 'react';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Box from '@mui/material/Box';
import FormControlLabel from '@mui/material/FormControlLabel';
import ListItemIcon from '@mui/material/ListItemIcon';
import ListItemText from '@mui/material/ListItemText';
import MenuItem from '@mui/material/MenuItem';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import Switch from '@mui/material/Switch';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import CheckIcon from '@mui/icons-material/Check';
import NotificationsActiveOutlinedIcon from '@mui/icons-material/NotificationsActiveOutlined';
import NotificationsNoneOutlinedIcon from '@mui/icons-material/NotificationsNoneOutlined';
import NotificationsOffOutlinedIcon from '@mui/icons-material/NotificationsOffOutlined';
import { useNotificationSettings, useRepos, useUpdateNotificationSettings } from '../../api/queries';
import {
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
import { useTranslation } from 'react-i18next';
import { MailLanguageSetting } from './MailLanguageSetting';

const USE_DEFAULT = '__default__';

function sameSettings(a: NotificationSettings, b: NotificationSettings): boolean {
  if (a.defaultMode !== b.defaultMode || a.repos.length !== b.repos.length) return false;
  const map = new Map(a.repos.map((r) => [String(r.repositoryId), r.mode]));
  return b.repos.every((r) => map.get(String(r.repositoryId)) === r.mode);
}

function NotificationsForm({ saved, repos }: { saved: NotificationSettings; repos: RepoSummary[] }) {
  const { t } = useTranslation();
  const [draft, setDraft] = useState<NotificationSettings>(saved);
  const update = useUpdateNotificationSettings();
  const notify = useNotify();
  const dirty = !sameSettings(draft, saved);
  const groupId = useId();
  const enabled = draft.defaultMode === 'ON';
  const DefaultIcon = enabled ? NotificationsActiveOutlinedIcon : NotificationsOffOutlinedIcon;
  const defaultOptionLabel = t('settings.notifications.useDefault', { mode: t(`common.notificationModes.${draft.defaultMode}`) });
  const optionLabel = (value: string) => (value === USE_DEFAULT ? defaultOptionLabel : t(`common.notificationModes.${value as NotificationMode}`));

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
        notify(t('settings.notifications.saved'));
      },
    });

  return (
    <Box>
      <Box sx={{ p: { xs: 2, sm: 2.5 } }}>
        <FormControlLabel
          labelPlacement="start"
          control={
            <Switch
              checked={enabled}
              onChange={(e) => setDraft((d) => ({ ...d, defaultMode: e.target.checked ? 'ON' : 'OFF' }))}
              slotProps={{ input: { 'aria-describedby': `${groupId}-default-help` } }}
            />
          }
          label={
            <Stack direction="row" spacing={1.25} sx={{ alignItems: 'flex-start', minWidth: 0 }}>
              <DefaultIcon aria-hidden sx={{ fontSize: 20, mt: 0.125, color: enabled ? 'text.primary' : 'text.secondary' }} />
              <Box sx={{ minWidth: 0 }}>
                <Typography component="span" sx={{ display: 'block', fontWeight: 650, fontSize: 14.5 }}>
                  {t('settings.notifications.defaultLabel')}
                </Typography>
                <Typography id={`${groupId}-default-help`} component="span" variant="body2" color="text.secondary" sx={{ display: 'block', mt: 0.25 }}>
                  {t(`settings.notifications.defaultHelp.${draft.defaultMode}`)}
                </Typography>
              </Box>
            </Stack>
          }
          sx={{
            m: 0,
            p: 1.5,
            pr: 0.75,
            width: '100%',
            alignItems: 'flex-start',
            justifyContent: 'space-between',
            gap: 2,
            border: 1,
            borderRadius: 2.5,
            borderColor: enabled ? 'primary.main' : 'dividerStrong',
            bgcolor: enabled ? 'background.subtle' : 'background.paper',
            boxShadow: enabled ? '0 0 0 1px var(--mui-palette-primary-main)' : 'none',
            transition: 'border-color 150ms ease-out, background-color 150ms ease-out, box-shadow 150ms ease-out',
            '&:hover': { borderColor: enabled ? 'primary.main' : 'text.secondary' },
            '& .MuiFormControlLabel-label': { flex: 1, minWidth: 0 },
          }}
        />
      </Box>

      <Box component="section" aria-labelledby={`${groupId}-overrides`} sx={{ borderTop: 1, borderColor: 'divider' }}>
        <Box sx={{ px: { xs: 2, sm: 2.5 }, pt: 2, pb: 1.5 }}>
          <Typography id={`${groupId}-overrides`} variant="subtitle1" component="h3" sx={{ fontWeight: 650 }}>
            {t('settings.notifications.overridesTitle')}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {t('settings.notifications.overridesHelp')}
          </Typography>
        </Box>
        {repos.length === 0 ? (
          <Typography variant="body2" color="text.secondary" sx={{ px: { xs: 2, sm: 2.5 }, pb: 2.5 }}>
            {t('settings.notifications.overridesEmpty')}
          </Typography>
        ) : (
          <Box component="ul" aria-label={t('settings.notifications.overridesLabel')} sx={{ listStyle: 'none', m: 0, p: 0 }}>
            {repos.map((repo) => {
              const value = overrideFor(repo.id);
              const overridden = value !== USE_DEFAULT;
              return (
                <Box
                  component="li"
                  key={repo.id}
                  sx={{
                    display: 'grid',
                    gridTemplateColumns: { xs: '1fr', sm: 'minmax(0, 1fr) 240px' },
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
                      {overridden ? <ToneBadge tone="low" icon={false} emphasis="outline" label={t('settings.notifications.custom')} /> : null}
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
                    slotProps={{
                      htmlInput: { 'aria-label': t('settings.notifications.repoLabel', { name: repo.displayName }) },
                      select: { renderValue: (selected) => optionLabel(selected as string) },
                    }}
                  >
                    {[USE_DEFAULT, ...NOTIFICATION_MODES].map((option) => (
                      <MenuItem key={option} value={option}>
                        <ListItemIcon>{option === value ? <CheckIcon fontSize="small" /> : null}</ListItemIcon>
                        <ListItemText>{optionLabel(option)}</ListItemText>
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
            {errorMessage(update.error, t('settings.notifications.saveFailed'))}
          </Alert>
        ) : null}
        <Stack direction="row" useFlexGap sx={{ alignItems: 'center', gap: 1.5, flexWrap: 'wrap' }}>
          <Button
            variant="contained"
            onClick={save}
            disabled={!dirty || update.isPending}
            startIcon={update.isPending ? <CircularProgress size={16} color="inherit" /> : null}
          >
            {t('settings.notifications.save')}
          </Button>
          {dirty ? (
            <Button onClick={() => setDraft(saved)} disabled={update.isPending}>
              {t('settings.notifications.discard')}
            </Button>
          ) : null}
          <Typography variant="body2" color="text.secondary" role="status" sx={{ display: 'inline-flex', alignItems: 'center', gap: 0.75 }}>
            {dirty ? (
              <>
                <Box component="span" aria-hidden sx={{ width: 8, height: 8, borderRadius: '50%', bgcolor: 'lamp.main' }} />
                {t('settings.notifications.unsaved')}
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
  const { t } = useTranslation();
  const settings = useNotificationSettings();
  const repos = useRepos();

  return (
    <SettingsSection
      id="notifications"
      title={t('settings.sections.notifications')}
      icon={<NotificationsNoneOutlinedIcon />}
      disablePadding
      description={t('settings.notifications.description')}
    >
      <Box sx={{ p: { xs: 2, sm: 2.5 }, borderBottom: 1, borderColor: 'divider' }}>
        <MailLanguageSetting />
      </Box>
      {settings.isPending || repos.isPending ? (
        <Stack spacing={1.25} sx={{ p: { xs: 2, sm: 2.5 } }} role="status" aria-label={t('settings.notifications.loading')}>
          <Skeleton variant="text" width={200} />
          <Skeleton variant="rounded" height={72} />
          <Skeleton variant="rounded" height={72} />
        </Stack>
      ) : settings.isError ? (
        <Box sx={{ p: 2 }}>
          <QueryError error={settings.error} what={t('settings.notifications.what')} onRetry={() => void settings.refetch()} />
        </Box>
      ) : repos.isError ? (
        <Box sx={{ p: 2 }}>
          <QueryError error={repos.error} what={t('settings.notifications.whatRepos')} onRetry={() => void repos.refetch()} />
        </Box>
      ) : (
        <NotificationsForm saved={settings.data} repos={repos.data} />
      )}
    </SettingsSection>
  );
}
