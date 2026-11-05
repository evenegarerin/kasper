import { useState, type FormEvent } from 'react';
import { Link as RouterLink, useSearchParams } from 'react-router';
import { useMutation } from '@tanstack/react-query';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Link from '@mui/material/Link';
import Stack from '@mui/material/Stack';
import CheckCircleOutlineIcon from '@mui/icons-material/CheckCircleOutlined';
import KeyRoundedIcon from '@mui/icons-material/KeyRounded';
import LinkOffRoundedIcon from '@mui/icons-material/LinkOffRounded';
import { isApiError } from '../../api/client';
import { authApi } from '../../api/endpoints';
import { errorMessage } from '../../components/errors';
import { AuthLayout } from './AuthLayout';
import { MIN_PASSWORD_LENGTH, PasswordField } from './PasswordField';

export function ResetConfirmPage() {
  const [params] = useSearchParams();
  const token = params.get('token') ?? '';
  const [password, setPassword] = useState('');
  const [repeat, setRepeat] = useState('');
  const [touched, setTouched] = useState(false);

  const confirm = useMutation({ mutationFn: () => authApi.confirmPasswordReset(token, password) });

  const tooShort = password.length < MIN_PASSWORD_LENGTH;
  const mismatch = repeat !== password;

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (!tooShort && !mismatch) confirm.mutate();
  };

  if (!token) {
    return (
      <AuthLayout title="Reset link incomplete" icon={<LinkOffRoundedIcon />} iconTone="critical">
        <Stack spacing={3}>
          <Alert severity="error">This link has no token. Open the link from the email again.</Alert>
          <Button component={RouterLink} to="/reset-password" variant="contained" size="large">
            Request a new link
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  if (confirm.isSuccess) {
    return (
      <AuthLayout title="Password changed" icon={<CheckCircleOutlineIcon />} iconTone="ok">
        <Stack spacing={3}>
          <Alert severity="success">Your new password is set. Log in with it now.</Alert>
          <Button component={RouterLink} to="/login" variant="contained" size="large">
            Log in
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  const err = confirm.error;
  const invalidToken = isApiError(err, 400) && err.code === 'invalid_token';

  return (
    <AuthLayout title="Choose a new password" icon={<KeyRoundedIcon />}>
      <Stack component="form" spacing={2.25} onSubmit={onSubmit} noValidate>
        {invalidToken ? (
          <Alert severity="error" role="alert">
            This reset link is invalid or has expired.{' '}
            <Link component={RouterLink} to="/reset-password">
              Request a new one
            </Link>
            .
          </Alert>
        ) : err ? (
          <Alert severity="error" role="alert">
            {errorMessage(err)}
          </Alert>
        ) : null}
        <PasswordField
          label="New password"
          autoComplete="new-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          onBlur={() => setTouched(true)}
          error={touched && tooShort}
          helperText={`At least ${MIN_PASSWORD_LENGTH} characters.`}
          required
          autoFocus
        />
        <PasswordField
          label="Repeat new password"
          autoComplete="new-password"
          value={repeat}
          onChange={(e) => setRepeat(e.target.value)}
          error={touched && mismatch}
          helperText={touched && mismatch ? 'The passwords don’t match.' : ' '}
          required
        />
        <Button
          type="submit"
          variant="contained"
          size="large"
          disabled={confirm.isPending}
          startIcon={confirm.isPending ? <CircularProgress size={18} color="inherit" /> : null}
        >
          Set new password
        </Button>
      </Stack>
    </AuthLayout>
  );
}
