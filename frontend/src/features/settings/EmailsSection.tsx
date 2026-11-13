import { useState, type FormEvent } from 'react';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import Box from '@mui/material/Box';
import IconButton from '@mui/material/IconButton';
import List from '@mui/material/List';
import ListItem from '@mui/material/ListItem';
import ListItemText from '@mui/material/ListItemText';
import Stack from '@mui/material/Stack';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import Tooltip from '@mui/material/Tooltip';
import AddIcon from '@mui/icons-material/Add';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutlined';
import VerifiedOutlinedIcon from '@mui/icons-material/VerifiedOutlined';
import MailOutlinedIcon from '@mui/icons-material/MailOutlined';
import MarkEmailUnreadOutlinedIcon from '@mui/icons-material/MarkEmailUnreadOutlined';
import { useAddEmail, useRemoveEmail } from '../../api/queries';
import type { User } from '../../api/types';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { errorMessage, isEmailRejected, looksLikeEmail } from '../../components/errors';
import { IconTile } from '../../components/IconTile';
import { useNotify } from '../../components/notifyContext';
import { ToneBadge } from '../../components/ToneBadge';
import { SettingsSection } from './SettingsSection';
import { SettingTarget } from './SettingTarget';
import { useTranslation } from 'react-i18next';

export function EmailsSection({ user }: { user: User }) {
  const { t } = useTranslation();
  const [email, setEmail] = useState('');
  const [toRemove, setToRemove] = useState<string | null>(null);
  const [invalid, setInvalid] = useState(false);
  const add = useAddEmail();
  const remove = useRemoveEmail();
  const notify = useNotify();

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    const value = email.trim();
    if (!value) return;
    if (!looksLikeEmail(value)) {
      setInvalid(true);
      return;
    }
    add.mutate(value, {
      onSuccess: () => {
        notify(t('settings.emails.sent', { email: value }));
        setEmail('');
      },
    });
  };

  const emailRejected = isEmailRejected(add.error);
  const showEmailError = invalid || emailRejected;

  return (
    <SettingsSection
      id="emails"
      title={t('settings.sections.emails')}
      icon={<MailOutlinedIcon />}
      description={t('settings.emails.description', { key: 'git config user.email' })}
      disablePadding
    >
      <SettingTarget id="emails-list" inset>
        <List aria-label={t('settings.emails.listLabel')} disablePadding>
          {user.emails.map((e, i) => {
            const primary = e.email === user.email;
            return (
              <ListItem
                key={e.email}
                divider={i < user.emails.length - 1}
                sx={{ px: { xs: 2, sm: 2.5 }, py: 1.5, alignItems: 'flex-start' }}
                secondaryAction={
                  primary ? undefined : (
                    <Tooltip title={t('settings.emails.remove', { email: e.email })}>
                      <IconButton edge="end" aria-label={t('settings.emails.remove', { email: e.email })} onClick={() => setToRemove(e.email)} sx={{ '&:hover': { color: 'error.main' } }}>
                        <DeleteOutlineIcon />
                      </IconButton>
                    </Tooltip>
                  )
                }
              >
                <IconTile size={36} iconSize={18} sx={{ display: { xs: 'none', sm: 'inline-grid' }, mr: 1.5 }}>
                  <MailOutlinedIcon />
                </IconTile>
                <ListItemText
                  sx={{ my: 0, minWidth: 0 }}
                  primary={e.email}
                  secondary={
                    <Stack component="span" direction="row" useFlexGap sx={{ mt: 0.75, gap: 0.75, flexWrap: 'wrap' }}>
                      {e.verified ? (
                        <ToneBadge tone="ok" label={t('settings.emails.verified')} icon={<VerifiedOutlinedIcon aria-hidden sx={{ fontSize: 14, ml: -0.25 }} />} />
                      ) : (
                        <ToneBadge
                          tone="moderate"
                          label={t('settings.emails.notVerified')}
                          icon={<MarkEmailUnreadOutlinedIcon aria-hidden sx={{ fontSize: 14, ml: -0.25 }} />}
                          sx={{ whiteSpace: 'normal', height: 'auto', minHeight: 22, py: 0.25 }}
                        />
                      )}
                      {primary ? <ToneBadge tone="unrated" emphasis="outline" icon={false} label={t('settings.emails.primary')} /> : null}
                    </Stack>
                  }
                  slotProps={{ primary: { sx: { fontWeight: 650, wordBreak: 'break-all' } }, secondary: { component: 'span' } }}
                />
              </ListItem>
            );
          })}
        </List>
      </SettingTarget>

      <SettingTarget id="emails-add" inset>
        <Box sx={{ px: { xs: 2, sm: 2.5 }, py: 2, borderTop: 1, borderColor: 'divider', bgcolor: 'background.subtle' }}>
          <Stack component="form" direction={{ xs: 'column', sm: 'row' }} spacing={1.5} onSubmit={onSubmit} noValidate sx={{ maxWidth: 560, alignItems: { sm: 'flex-start' } }}>
            <TextField
              label={t('settings.emails.add')}
              type="email"
              size="small"
              autoComplete="email"
              value={email}
              onChange={(ev) => {
                setEmail(ev.target.value);
                setInvalid(false);
                if (add.error) add.reset();
              }}
              error={showEmailError}
              helperText={showEmailError ? t('common.errors.invalidEmail') : undefined}
              sx={{ '& .MuiInputBase-root': { bgcolor: 'background.paper' } }}
            />
            <Button type="submit" variant="outlined" startIcon={<AddIcon />} disabled={add.isPending || !email.trim()} sx={{ flexShrink: 0, minHeight: 40 }}>
              {t('settings.emails.addSubmit')}
            </Button>
          </Stack>
          <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>
            {t('settings.emails.addHelp')}
          </Typography>
          {add.error && !emailRejected ? (
            <Alert severity="error" sx={{ mt: 1.5, maxWidth: 560 }}>
              {errorMessage(add.error, t('settings.emails.addFailed'))}
            </Alert>
          ) : null}
        </Box>
      </SettingTarget>

      <ConfirmDialog
        open={toRemove !== null}
        title={t('settings.emails.removeTitle', { email: toRemove ?? '' })}
        confirmLabel={t('settings.emails.removeConfirm')}
        pending={remove.isPending}
        error={remove.error ? errorMessage(remove.error) : null}
        onClose={() => {
          setToRemove(null);
          remove.reset();
        }}
        onConfirm={() => {
          if (!toRemove) return;
          remove.mutate(toRemove, {
            onSuccess: () => {
              notify(t('settings.emails.removed', { email: toRemove }));
              setToRemove(null);
            },
          });
        }}
      >
        {t('settings.emails.removeBody', { key: 'git user.email' })}
      </ConfirmDialog>
    </SettingsSection>
  );
}
