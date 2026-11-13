import { Link as RouterLink, useSearchParams } from 'react-router';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Link from '@mui/material/Link';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import LinkOffRoundedIcon from '@mui/icons-material/LinkOffRounded';
import NotificationsOffOutlinedIcon from '@mui/icons-material/NotificationsOffOutlined';
import UnsubscribeOutlinedIcon from '@mui/icons-material/UnsubscribeOutlined';
import { Trans, useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useUnsubscribe } from '../../api/queries';
import { errorMessage } from '../../components/errors';
import { AuthLayout } from './AuthLayout';

export function UnsubscribePage() {
  const { t } = useTranslation();
  const [params] = useSearchParams();
  const token = params.get('token')?.trim() ?? '';
  const unsubscribe = useUnsubscribe();
  const invalidToken = isApiError(unsubscribe.error, 400);

  if (!token || invalidToken) {
    return (
      <AuthLayout title={t('auth.unsubscribe.invalidTitle')} icon={<LinkOffRoundedIcon />} iconTone="critical">
        <Stack spacing={3}>
          <Alert severity="error">{token ? t('auth.unsubscribe.invalid') : t('auth.unsubscribe.incomplete')}</Alert>
          <Typography color="text.secondary">{t('auth.unsubscribe.invalidHelp')}</Typography>
          <Button component={RouterLink} to="/app/settings?section=notifications" variant="contained" size="large">
            {t('auth.unsubscribe.openSettings')}
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  if (unsubscribe.isSuccess) {
    return (
      <AuthLayout title={t('auth.unsubscribe.doneTitle')} icon={<NotificationsOffOutlinedIcon />} iconTone="ok">
        <Stack spacing={3}>
          <Alert severity="success">{t('auth.unsubscribe.done')}</Alert>
          <Typography color="text.secondary">
            <Trans i18nKey="auth.unsubscribe.doneHelp" components={{ anchor: <Link component={RouterLink} to="/app/settings?section=notifications" /> }} />
          </Typography>
        </Stack>
      </AuthLayout>
    );
  }

  return (
    <AuthLayout title={t('auth.unsubscribe.title')} subtitle={t('auth.unsubscribe.subtitle')} icon={<UnsubscribeOutlinedIcon />}>
      <Stack spacing={3}>
        {unsubscribe.isError ? (
          <Alert severity="error" role="alert">
            {errorMessage(unsubscribe.error)}
          </Alert>
        ) : null}
        <Button
          variant="contained"
          size="large"
          onClick={() => unsubscribe.mutate(token)}
          disabled={unsubscribe.isPending}
          startIcon={unsubscribe.isPending ? <CircularProgress size={18} color="inherit" /> : null}
        >
          {unsubscribe.isPending
            ? t('auth.unsubscribe.submitting')
            : unsubscribe.isError
              ? t('common.actions.tryAgain')
              : t('auth.unsubscribe.submit')}
        </Button>
        <Typography variant="body2" color="text.secondary">
          {t('auth.unsubscribe.keepHint')}
        </Typography>
      </Stack>
    </AuthLayout>
  );
}
