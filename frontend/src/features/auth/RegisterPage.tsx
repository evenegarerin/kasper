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
import { errorMessage, isEmailRejected, looksLikeEmail } from '../../components/errors';
import { AuthLayout } from './AuthLayout';
import { MIN_PASSWORD_LENGTH, PasswordField } from './PasswordField';
import { Trans, useTranslation } from 'react-i18next';

export function RegisterPage() {
  const { t } = useTranslation();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [touched, setTouched] = useState(false);
  const [emailTouched, setEmailTouched] = useState(false);

  const register = useMutation({ mutationFn: () => authApi.register(email.trim(), password) });

  const tooShort = password.length < MIN_PASSWORD_LENGTH;
  const showPasswordError = touched && tooShort;
  const emailInvalid = !looksLikeEmail(email);

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    setEmailTouched(true);
    if (tooShort || emailInvalid) return;
    register.mutate();
  };

  if (register.isSuccess) {
    return (
      <AuthLayout title={t('auth.register.sentTitle')} icon={<MarkEmailReadOutlinedIcon />} iconTone="ok">
        <Stack spacing={3}>
          <Typography>
            <Trans i18nKey="auth.register.sent" values={{ email: email.trim() }} components={{ strong: <strong /> }} />
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {t('auth.register.sentHelp')}
          </Typography>
          <Button component={RouterLink} to="/login" variant="contained" size="large">
            {t('auth.register.goToLogin')}
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  const err = register.error;
  const emailRejected = isEmailRejected(err);
  const showEmailError = (emailTouched && emailInvalid) || emailRejected;
  return (
    <AuthLayout title={t('auth.register.title')} subtitle={t('auth.register.subtitle')}>
      <Stack component="form" spacing={2.25} onSubmit={onSubmit} noValidate>
        {err && !emailRejected ? (
          <Alert severity="error" role="alert">
            {isApiError(err, 400) && err.code === 'validation_failed'
              ? t('auth.register.validationFailed', { min: MIN_PASSWORD_LENGTH })
              : errorMessage(err)}
          </Alert>
        ) : null}
        <TextField
          label={t('auth.fields.email')}
          type="email"
          autoComplete="email"
          value={email}
          onChange={(e) => {
            setEmail(e.target.value);
            if (emailRejected) register.reset();
          }}
          onBlur={() => {
            if (email.trim()) setEmailTouched(true);
          }}
          error={showEmailError}
          helperText={showEmailError ? t('common.errors.invalidEmail') : t('auth.register.emailHelp', { command: 'git config user.email' })}
          required
          autoFocus
        />
        <PasswordField
          label={t('auth.fields.password')}
          autoComplete="new-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          onBlur={() => setTouched(true)}
          error={showPasswordError}
          helperText={
            showPasswordError
              ? t('auth.register.passwordTooShort', { min: MIN_PASSWORD_LENGTH, length: password.length })
              : t('auth.register.passwordHelp', { min: MIN_PASSWORD_LENGTH })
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
          {register.isPending ? t('auth.register.submitting') : t('auth.register.submit')}
        </Button>
        <Typography variant="body2" color="text.secondary" sx={{ pt: 2.5, mt: 0.5, borderTop: 1, borderColor: 'divider', textAlign: 'center' }}>
          {t('auth.register.haveAccount')}{' '}
          <Link component={RouterLink} to="/login" sx={{ fontWeight: 600 }}>
            {t('auth.register.login')}
          </Link>
        </Typography>
      </Stack>
    </AuthLayout>
  );
}
