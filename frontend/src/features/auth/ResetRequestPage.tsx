import { useState, type FormEvent } from 'react';
import { Link as RouterLink } from 'react-router';
import { useMutation } from '@tanstack/react-query';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Link from '@mui/material/Link';
import Stack from '@mui/material/Stack';
import TextField from '@mui/material/TextField';
import LockResetRoundedIcon from '@mui/icons-material/LockResetRounded';
import MarkEmailReadOutlinedIcon from '@mui/icons-material/MarkEmailReadOutlined';
import { authApi } from '../../api/endpoints';
import { errorMessage } from '../../components/errors';
import { AuthLayout } from './AuthLayout';
import { Trans, useTranslation } from 'react-i18next';

export function ResetRequestPage() {
  const { t } = useTranslation();
  const [email, setEmail] = useState('');
  const request = useMutation({ mutationFn: () => authApi.requestPasswordReset(email.trim()) });

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (email.trim()) request.mutate();
  };

  if (request.isSuccess) {
    return (
      <AuthLayout title={t('auth.resetRequest.sentTitle')} icon={<MarkEmailReadOutlinedIcon />} iconTone="ok">
        <Stack spacing={3}>
          <Alert severity="success">
            <Trans i18nKey="auth.resetRequest.sent" values={{ email: email.trim() }} components={{ strong: <strong /> }} />
          </Alert>
          <Button component={RouterLink} to="/login" variant="outlined" size="large">
            {t('auth.resetRequest.backToLogin')}
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  return (
    <AuthLayout title={t('auth.resetRequest.title')} icon={<LockResetRoundedIcon />} subtitle={t('auth.resetRequest.subtitle')}>
      <Stack component="form" spacing={2.25} onSubmit={onSubmit} noValidate>
        {request.error ? <Alert severity="error">{errorMessage(request.error)}</Alert> : null}
        <TextField
          label={t('auth.fields.email')}
          type="email"
          autoComplete="email"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          required
          autoFocus
        />
        <Button
          type="submit"
          variant="contained"
          size="large"
          disabled={request.isPending || !email.trim()}
          startIcon={request.isPending ? <CircularProgress size={18} color="inherit" /> : null}
        >
          {t('auth.resetRequest.submit')}
        </Button>
        <Link component={RouterLink} to="/login" variant="body2" sx={{ alignSelf: 'center', pt: 0.5, fontWeight: 600 }}>
          {t('auth.resetRequest.backToLogin')}
        </Link>
      </Stack>
    </AuthLayout>
  );
}
