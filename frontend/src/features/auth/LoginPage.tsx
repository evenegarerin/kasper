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

function safeRedirect(from: unknown): string {
  return typeof from === 'string' && from.startsWith('/app') ? from : '/app';
}

export function LoginPage() {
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
    <AuthLayout title="Log in" subtitle="See your repositories and what Kasper found in them.">
      <Stack component="form" spacing={2.25} onSubmit={onSubmit} noValidate>
        {notVerified ? (
          <Alert severity="info" role="alert">
            <strong>Verify your email first.</strong> We sent a link to {email.trim() || 'your address'} when you
            registered. Open it, then log in again. Check your spam folder if you can’t find it.
          </Alert>
        ) : err ? (
          <Alert severity="error" role="alert">
            {isApiError(err, 401) ? 'Email or password is wrong.' : errorMessage(err)}
          </Alert>
        ) : null}
        <TextField
          label="Email"
          type="email"
          autoComplete="email"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          required
          autoFocus
        />
        <PasswordField
          label="Password"
          autoComplete="current-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          required
        />
        <Stack direction="row" sx={{ justifyContent: 'flex-end', mt: '8px !important' }}>
          <Link component={RouterLink} to="/reset-password" variant="body2" sx={{ fontWeight: 600 }}>
            Forgot your password?
          </Link>
        </Stack>
        <Button
          type="submit"
          variant="contained"
          size="large"
          disabled={login.isPending || !email || !password}
          startIcon={login.isPending ? <CircularProgress size={18} color="inherit" /> : null}
        >
          {login.isPending ? 'Logging in…' : 'Log in'}
        </Button>
        <Typography variant="body2" color="text.secondary" sx={{ pt: 2.5, mt: 0.5, borderTop: 1, borderColor: 'divider', textAlign: 'center' }}>
          New to Kasper?{' '}
          <Link component={RouterLink} to="/register" sx={{ fontWeight: 600 }}>
            Create an account
          </Link>
        </Typography>
        {/* Literal DEV guard so production builds drop the demo credentials. */}
        {import.meta.env.DEV && config.useMocks ? (
          <Alert severity="warning" variant="outlined">
            Mock mode. Use <code>demo@kasper.dev</code> / <code>correct horse battery</code>, or{' '}
            <code>unverified@kasper.dev</code> with the same password to see the verification hint.
          </Alert>
        ) : null}
      </Stack>
    </AuthLayout>
  );
}
