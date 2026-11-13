import { useId, useState, type FormEvent, type ReactNode } from 'react';
import { useNavigate } from 'react-router';
import { useQueryClient } from '@tanstack/react-query';
import Alert from '@mui/material/Alert';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Dialog from '@mui/material/Dialog';
import DialogActions from '@mui/material/DialogActions';
import DialogContent from '@mui/material/DialogContent';
import DialogTitle from '@mui/material/DialogTitle';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import DeleteForeverOutlinedIcon from '@mui/icons-material/DeleteForeverOutlined';
import FileDownloadOutlinedIcon from '@mui/icons-material/FileDownloadOutlined';
import ManageAccountsOutlinedIcon from '@mui/icons-material/ManageAccountsOutlined';
import { useTranslation } from 'react-i18next';
import { isApiError, refreshCsrf } from '../../api/client';
import { useDeleteAccount, useExportData } from '../../api/queries';
import { saveBlob } from '../../components/download';
import { errorMessage, rejectedFields } from '../../components/errors';
import { useNotify } from '../../components/notifyContext';
import { PasswordField } from '../auth/PasswordField';
import { SettingsSection } from './SettingsSection';
import { SettingTarget } from './SettingTarget';

export const EXPORT_FILENAME = 'kasper-export.json';

const DELETED_ITEMS = ['repos', 'tokens', 'account'] as const;

function AccountRow({ title, body, action, children, titleColor }: { title: string; body: ReactNode; action: ReactNode; children?: ReactNode; titleColor?: string }) {
  return (
    <Box sx={{ px: { xs: 2, sm: 2.5 }, py: 2.25 }}>
      <Stack direction={{ xs: 'column', sm: 'row' }} sx={{ gap: 2, alignItems: { xs: 'flex-start', sm: 'center' }, justifyContent: 'space-between' }}>
        <Box sx={{ minWidth: 0, maxWidth: 620 }}>
          <Typography variant="subtitle1" component="h3" sx={{ fontWeight: 650, color: titleColor }}>
            {title}
          </Typography>
          <Typography variant="body2" color="text.secondary" sx={{ mt: 0.25 }}>
            {body}
          </Typography>
        </Box>
        <Box sx={{ flexShrink: 0 }}>{action}</Box>
      </Stack>
      {children}
    </Box>
  );
}

function DeleteAccountDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const { t } = useTranslation();
  const titleId = useId();
  const [password, setPassword] = useState('');
  const remove = useDeleteAccount();
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const notify = useNotify();

  const wrongPassword = isApiError(remove.error, 403) && remove.error.code === 'invalid_password';
  const missingPassword = rejectedFields(remove.error).includes('password');
  const fieldError = wrongPassword ? t('settings.account.delete.wrongPassword') : missingPassword ? t('settings.account.delete.passwordRequired') : null;
  const generalError = remove.error && !fieldError ? errorMessage(remove.error) : null;

  const handleClose = () => {
    if (remove.isPending) return;
    onClose();
    setPassword('');
    remove.reset();
  };

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (!password) return;
    remove.mutate(password, {
      onSuccess: async () => {
        await refreshCsrf().catch(() => undefined);
        navigate('/', { replace: true });
        queryClient.clear();
        notify(t('settings.account.delete.done'));
      },
    });
  };

  return (
    <Dialog open={open} onClose={handleClose} aria-labelledby={titleId} maxWidth="xs" fullWidth>
      <Box component="form" onSubmit={onSubmit} noValidate>
        <DialogTitle id={titleId}>{t('settings.account.delete.title')}</DialogTitle>
        <DialogContent>
          <Typography color="text.secondary">{t('settings.account.delete.intro')}</Typography>
          <Box component="ul" sx={{ pl: 2.5, my: 1.5, color: 'text.secondary', '& li + li': { mt: 0.5 } }}>
            {DELETED_ITEMS.map((item) => (
              <Typography component="li" key={item}>
                {t(`settings.account.delete.items.${item}`)}
              </Typography>
            ))}
          </Box>
          <Alert severity="warning" sx={{ mb: 2.5 }}>
            {t('settings.account.delete.irreversible')}
          </Alert>
          {generalError ? (
            <Alert severity="error" role="alert" sx={{ mb: 2 }}>
              {generalError}
            </Alert>
          ) : null}
          <PasswordField
            label={t('auth.fields.password')}
            value={password}
            onChange={(e) => {
              setPassword(e.target.value);
              if (remove.error) remove.reset();
            }}
            autoComplete="current-password"
            autoFocus
            required
            fullWidth
            error={fieldError !== null}
            helperText={fieldError ?? t('settings.account.delete.passwordHelp')}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={handleClose} disabled={remove.isPending}>
            {t('common.actions.cancel')}
          </Button>
          <Button
            type="submit"
            color="error"
            variant="contained"
            disabled={remove.isPending || !password}
            startIcon={remove.isPending ? <CircularProgress size={16} color="inherit" /> : null}
          >
            {t('settings.account.delete.confirm')}
          </Button>
        </DialogActions>
      </Box>
    </Dialog>
  );
}

export function AccountSection() {
  const { t } = useTranslation();
  const exportData = useExportData();
  const [deleteOpen, setDeleteOpen] = useState(false);

  const download = () =>
    exportData.mutate(undefined, {
      onSuccess: (blob) => saveBlob(blob, EXPORT_FILENAME),
    });

  return (
    <SettingsSection
      id="account"
      title={t('settings.sections.account')}
      icon={<ManageAccountsOutlinedIcon />}
      description={t('settings.account.description')}
      disablePadding
    >
      <SettingTarget id="account-export" inset>
        <AccountRow
          title={t('settings.account.export.title')}
          body={t('settings.account.export.body')}
          action={
            <Button
              variant="outlined"
              onClick={download}
              disabled={exportData.isPending}
              startIcon={exportData.isPending ? <CircularProgress size={16} color="inherit" /> : <FileDownloadOutlinedIcon />}
            >
              {exportData.isPending ? t('settings.account.export.pending') : t('settings.account.export.button')}
            </Button>
          }
        >
          {exportData.error ? (
            <Alert severity="error" role="alert" sx={{ mt: 2 }}>
              {errorMessage(exportData.error, t('settings.account.export.failed'))}
            </Alert>
          ) : null}
        </AccountRow>
      </SettingTarget>
      <SettingTarget id="account-delete" inset sx={{ borderTop: 1, borderColor: 'divider' }}>
        <AccountRow
          title={t('settings.account.delete.heading')}
          titleColor="error.main"
          body={t('settings.account.delete.body')}
          action={
            <Button variant="outlined" color="error" startIcon={<DeleteForeverOutlinedIcon />} onClick={() => setDeleteOpen(true)}>
              {t('settings.account.delete.open')}
            </Button>
          }
        />
      </SettingTarget>
      <DeleteAccountDialog open={deleteOpen} onClose={() => setDeleteOpen(false)} />
    </SettingsSection>
  );
}
