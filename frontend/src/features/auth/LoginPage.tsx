import { useState, type FormEvent } from 'react';
import { Link as RouterLink, useLocation, useNavigate } from 'react-router';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Link from '@mui/material/Link';
import Stack from '@mui/material/Stack';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import { isApiError, refreshCsrf } from '../../api/client';
import { authApi } from '../../api/endpoints';
import { queryKeys } from '../../api/queries';
import { errorMessage } from '../../components/errors';
import { config } from '../../config';
import { AuthLayout } from './AuthLayout';
import { PasswordField } from './PasswordField';
import { Trans, useTranslation } from 'react-i18next';

function safeRedirect(from: unknown): string {
  return typeof from === 'string' && from.startsWith('/app') ? from : '/app';
}

export function LoginPage() {
  const { t } = useTranslation();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const navigate = useNavigate();
  const location = useLocation();
  const queryClient = useQueryClient();

  const login = useMutation({
    mutationFn: () => authApi.login(email.trim(), password),
    onSuccess: async (user) => {
      // Spring rotates the CSRF token on authentication.
      await refreshCsrf().catch(() => undefined);
      queryClient.setQueryData(queryKeys.me, user);
      navigate(safeRedirect((location.state as { from?: unknown } | null)?.from), { replace: true });
    },
  });

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    login.mutate();
  };

  const err = login.error;
  const notVerified = isApiError(err, 403) && err.code === 'email_not_verified';

  return (
    <AuthLayout title={t('auth.login.title')} subtitle={t('auth.login.subtitle')}>
      <Stack component="form" spacing={2.25} onSubmit={onSubmit} noValidate>
        {notVerified ? (
          <Alert severity="info" role="alert">
            <Trans
              i18nKey="auth.login.notVerified"
              values={{ email: email.trim() || t('auth.login.yourAddress') }}
              components={{ strong: <strong /> }}
            />
          </Alert>
        ) : err ? (
          <Alert severity="error" role="alert">
            {isApiError(err, 401) ? t('auth.login.wrongCredentials') : errorMessage(err)}
          </Alert>
        ) : null}
        <TextField
          label={t('auth.fields.email')}
          type="email"
          autoComplete="email"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          required
          autoFocus
        />
        <PasswordField
          label={t('auth.fields.password')}
          autoComplete="current-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          required
        />
        <Stack direction="row" sx={{ justifyContent: 'flex-end', mt: '8px !important' }}>
          <Link component={RouterLink} to="/reset-password" variant="body2" sx={{ fontWeight: 600 }}>
            {t('auth.login.forgot')}
          </Link>
        </Stack>
        <Button
          type="submit"
          variant="contained"
          size="large"
          disabled={login.isPending || !email || !password}
          startIcon={login.isPending ? <CircularProgress size={18} color="inherit" /> : null}
        >
          {login.isPending ? t('auth.login.submitting') : t('auth.login.submit')}
        </Button>
        <Typography variant="body2" color="text.secondary" sx={{ pt: 2.5, mt: 0.5, borderTop: 1, borderColor: 'divider', textAlign: 'center' }}>
          {t('auth.login.newHere')}{' '}
          <Link component={RouterLink} to="/register" sx={{ fontWeight: 600 }}>
            {t('auth.login.register')}
          </Link>
        </Typography>
        {/* Literal DEV guard so production builds drop the demo credentials. */}
        {import.meta.env.DEV && config.useMocks ? (
          <Alert severity="warning" variant="outlined">
            <Trans
              i18nKey="auth.login.mockHint"
              values={{ email: 'demo@kasper.dev', password: 'correct horse battery', unverified: 'unverified@kasper.dev' }}
              components={{ code: <code /> }}
            />
          </Alert>
        ) : null}
      </Stack>
    </AuthLayout>
  );
}
