import { Link as RouterLink, useSearchParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import ErrorOutlineRoundedIcon from '@mui/icons-material/ErrorOutlineRounded';
import LinkOffRoundedIcon from '@mui/icons-material/LinkOffRounded';
import MarkEmailUnreadOutlinedIcon from '@mui/icons-material/MarkEmailUnreadOutlined';
import VerifiedRoundedIcon from '@mui/icons-material/VerifiedRounded';
import { isApiError } from '../../api/client';
import { authApi } from '../../api/endpoints';
import { errorMessage } from '../../components/errors';
import { AuthLayout } from './AuthLayout';
import { useTranslation } from 'react-i18next';

/**
 * Verifies the token from the email link on mount. A query (not an effect + mutation) is
 * used so React Strict Mode and re-renders never send the one-time token twice.
 */
export function VerifyPage() {
  const { t } = useTranslation();
  const [params] = useSearchParams();
  const token = params.get('token') ?? '';

  const verify = useQuery({
    queryKey: ['verify-email', token],
    queryFn: () => authApi.verify(token).then(() => true),
    enabled: token !== '',
    retry: false,
    staleTime: Infinity,
    gcTime: Infinity,
  });

  if (!token) {
    return (
      <AuthLayout title={t('auth.verify.incompleteTitle')} icon={<LinkOffRoundedIcon />} iconTone="critical">
        <Alert severity="error">{t('auth.verify.incomplete')}</Alert>
      </AuthLayout>
    );
  }

  if (verify.isPending) {
    return (
      <AuthLayout title={t('auth.verify.pendingTitle')} icon={<MarkEmailUnreadOutlinedIcon />}>
        <Stack direction="row" spacing={2} sx={{ alignItems: 'center' }} role="status">
          <CircularProgress size={24} />
          <Typography>{t('auth.verify.pending')}</Typography>
        </Stack>
      </AuthLayout>
    );
  }

  if (verify.isError) {
    const invalid = isApiError(verify.error, 400);
    return (
      <AuthLayout title={t('auth.verify.failedTitle')} icon={<ErrorOutlineRoundedIcon />} iconTone="critical">
        <Stack spacing={3}>
          <Alert severity="error">
            {invalid ? t('auth.verify.invalid') : errorMessage(verify.error)}
          </Alert>
          <Button component={RouterLink} to="/login" variant="contained" size="large">
            {t('auth.verify.goToLogin')}
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  return (
    <AuthLayout title={t('auth.verify.doneTitle')} icon={<VerifiedRoundedIcon />} iconTone="ok">
      <Stack spacing={3}>
        <Alert severity="success">{t('auth.verify.done')}</Alert>
        <Button component={RouterLink} to="/login" variant="contained" size="large">
          {t('auth.verify.login')}
        </Button>
      </Stack>
    </AuthLayout>
  );
}
