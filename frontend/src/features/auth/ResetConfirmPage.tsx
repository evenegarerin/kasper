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
import { Trans, useTranslation } from 'react-i18next';

export function ResetConfirmPage() {
  const { t } = useTranslation();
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
      <AuthLayout title={t('auth.resetConfirm.incompleteTitle')} icon={<LinkOffRoundedIcon />} iconTone="critical">
        <Stack spacing={3}>
          <Alert severity="error">{t('auth.resetConfirm.incomplete')}</Alert>
          <Button component={RouterLink} to="/reset-password" variant="contained" size="large">
            {t('auth.resetConfirm.requestNew')}
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  if (confirm.isSuccess) {
    return (
      <AuthLayout title={t('auth.resetConfirm.doneTitle')} icon={<CheckCircleOutlineIcon />} iconTone="ok">
        <Stack spacing={3}>
          <Alert severity="success">{t('auth.resetConfirm.done')}</Alert>
          <Button component={RouterLink} to="/login" variant="contained" size="large">
            {t('auth.resetConfirm.login')}
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  const err = confirm.error;
  const invalidToken = isApiError(err, 400) && err.code === 'invalid_token';

  return (
    <AuthLayout title={t('auth.resetConfirm.title')} icon={<KeyRoundedIcon />}>
      <Stack component="form" spacing={2.25} onSubmit={onSubmit} noValidate>
        {invalidToken ? (
          <Alert severity="error" role="alert">
            <Trans i18nKey="auth.resetConfirm.invalidToken" components={{ anchor: <Link component={RouterLink} to="/reset-password" /> }} />
          </Alert>
        ) : err ? (
          <Alert severity="error" role="alert">
            {errorMessage(err)}
          </Alert>
        ) : null}
        <PasswordField
          label={t('auth.fields.newPassword')}
          autoComplete="new-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          onBlur={() => setTouched(true)}
          error={touched && tooShort}
          helperText={t('auth.resetConfirm.passwordHelp', { min: MIN_PASSWORD_LENGTH })}
          required
          autoFocus
        />
        <PasswordField
          label={t('auth.fields.repeatPassword')}
          autoComplete="new-password"
          value={repeat}
          onChange={(e) => setRepeat(e.target.value)}
          error={touched && mismatch}
          helperText={touched && mismatch ? t('auth.resetConfirm.mismatch') : ' '}
          required
        />
        <Button
          type="submit"
          variant="contained"
          size="large"
          disabled={confirm.isPending}
          startIcon={confirm.isPending ? <CircularProgress size={18} color="inherit" /> : null}
        >
          {t('auth.resetConfirm.submit')}
        </Button>
      </Stack>
    </AuthLayout>
  );
}
