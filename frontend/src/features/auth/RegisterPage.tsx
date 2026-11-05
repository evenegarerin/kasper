import { useState, type FormEvent } from 'react';
import { Link as RouterLink } from 'react-router';
import { useMutation } from '@tanstack/react-query';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Link from '@mui/material/Link';
import Stack from '@mui/material/Stack';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import MarkEmailReadOutlinedIcon from '@mui/icons-material/MarkEmailReadOutlined';
import { isApiError } from '../../api/client';
import { authApi } from '../../api/endpoints';
import { errorMessage } from '../../components/errors';
import { AuthLayout } from './AuthLayout';
import { MIN_PASSWORD_LENGTH, PasswordField } from './PasswordField';

export function RegisterPage() {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [touched, setTouched] = useState(false);

  const register = useMutation({ mutationFn: () => authApi.register(email.trim(), password) });

  const tooShort = password.length < MIN_PASSWORD_LENGTH;
  const showPasswordError = touched && tooShort;

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (tooShort || !email.trim()) return;
    register.mutate();
  };

  if (register.isSuccess) {
    return (
      <AuthLayout title="Check your inbox">
        <Stack spacing={3}>
          <Stack direction="row" spacing={2} sx={{ alignItems: 'flex-start' }}>
            <MarkEmailReadOutlinedIcon color="success" sx={{ fontSize: 40 }} aria-hidden="true" />
            <Typography>
              We sent a verification link to <strong>{email.trim()}</strong>. Open it to activate your account, then
              log in.
            </Typography>
          </Stack>
          <Typography variant="body2" color="text.secondary">
            Nothing arrived after a few minutes? Check your spam folder, or register again with the correct address.
          </Typography>
          <Button component={RouterLink} to="/login" variant="contained">
            Go to log in
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  const err = register.error;
  return (
    <AuthLayout title="Create your account" subtitle="You’ll verify your email address next.">
      <Stack component="form" spacing={2} onSubmit={onSubmit} noValidate>
        {err ? (
          <Alert severity="error" role="alert">
            {isApiError(err, 400) && err.code === 'validation_failed'
              ? 'Check your email address and use a password with at least 12 characters.'
              : errorMessage(err)}
          </Alert>
        ) : null}
        <TextField
          label="Email"
          type="email"
          autoComplete="email"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          helperText="Use the address you commit with (git config user.email)."
          required
          autoFocus
        />
        <PasswordField
          label="Password"
          autoComplete="new-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          onBlur={() => setTouched(true)}
          error={showPasswordError}
          helperText={
            showPasswordError
              ? `Use at least ${MIN_PASSWORD_LENGTH} characters (${password.length} so far).`
              : `At least ${MIN_PASSWORD_LENGTH} characters. A few random words work well.`
          }
          required
        />
        <Button
          type="submit"
          variant="contained"
          size="large"
          disabled={register.isPending}
          startIcon={register.isPending ? <CircularProgress size={18} color="inherit" /> : null}
        >
          {register.isPending ? 'Creating account…' : 'Create account'}
        </Button>
        <Typography variant="body2" color="text.secondary">
          Already have an account?{' '}
          <Link component={RouterLink} to="/login">
            Log in
          </Link>
        </Typography>
      </Stack>
    </AuthLayout>
  );
}
