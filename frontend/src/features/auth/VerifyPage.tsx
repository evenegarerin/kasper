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

/**
 * Verifies the token from the email link on mount. A query (not an effect + mutation) is
 * used so React Strict Mode and re-renders never send the one-time token twice.
 */
export function VerifyPage() {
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
      <AuthLayout title="Verification link incomplete" icon={<LinkOffRoundedIcon />} iconTone="critical">
        <Alert severity="error">This link has no token. Open the link from the email again, or copy the full address.</Alert>
      </AuthLayout>
    );
  }

  if (verify.isPending) {
    return (
      <AuthLayout title="Verifying your email" icon={<MarkEmailUnreadOutlinedIcon />}>
        <Stack direction="row" spacing={2} sx={{ alignItems: 'center' }} role="status">
          <CircularProgress size={24} />
          <Typography>One moment…</Typography>
        </Stack>
      </AuthLayout>
    );
  }

  if (verify.isError) {
    const invalid = isApiError(verify.error, 400);
    return (
      <AuthLayout title="We couldn’t verify this link" icon={<ErrorOutlineRoundedIcon />} iconTone="critical">
        <Stack spacing={3}>
          <Alert severity="error">
            {invalid ? 'The link is invalid or has expired. It may already have been used.' : errorMessage(verify.error)}
          </Alert>
          <Button component={RouterLink} to="/login" variant="contained" size="large">
            Go to log in
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  return (
    <AuthLayout title="Email verified" icon={<VerifiedRoundedIcon />} iconTone="ok">
      <Stack spacing={3}>
        <Alert severity="success">Your address is verified. Pushes from it will now be scanned.</Alert>
        <Button component={RouterLink} to="/login" variant="contained" size="large">
          Log in
        </Button>
      </Stack>
    </AuthLayout>
  );
}
