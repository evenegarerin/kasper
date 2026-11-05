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

export function ResetRequestPage() {
  const [email, setEmail] = useState('');
  const request = useMutation({ mutationFn: () => authApi.requestPasswordReset(email.trim()) });

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (email.trim()) request.mutate();
  };

  if (request.isSuccess) {
    return (
      <AuthLayout title="Check your inbox" icon={<MarkEmailReadOutlinedIcon />} iconTone="ok">
        <Stack spacing={3}>
          <Alert severity="success">
            If <strong>{email.trim()}</strong> belongs to an account, we sent a link to reset the password. It expires
            soon, so use it today.
          </Alert>
          <Button component={RouterLink} to="/login" variant="outlined" size="large">
            Back to log in
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  return (
    <AuthLayout title="Reset your password" icon={<LockResetRoundedIcon />} subtitle="We’ll email you a link to choose a new one.">
      <Stack component="form" spacing={2.25} onSubmit={onSubmit} noValidate>
        {request.error ? <Alert severity="error">{errorMessage(request.error)}</Alert> : null}
        <TextField
          label="Email"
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
          Send reset link
        </Button>
        <Link component={RouterLink} to="/login" variant="body2" sx={{ alignSelf: 'center', pt: 0.5, fontWeight: 600 }}>
          Back to log in
        </Link>
      </Stack>
    </AuthLayout>
  );
}
