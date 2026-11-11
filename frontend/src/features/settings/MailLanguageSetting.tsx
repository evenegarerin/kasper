import { useId } from 'react';
import Alert from '@mui/material/Alert';
import Box from '@mui/material/Box';
import CircularProgress from '@mui/material/CircularProgress';
import ListItemIcon from '@mui/material/ListItemIcon';
import ListItemText from '@mui/material/ListItemText';
import MenuItem from '@mui/material/MenuItem';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import CheckIcon from '@mui/icons-material/Check';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useMe, useUpdateMailLanguage } from '../../api/queries';
import { MAIL_LANGUAGES, type MailLanguage } from '../../api/types';
import { errorMessage } from '../../components/errors';
import { useNotify } from '../../components/notifyContext';

function isMailLanguage(value: string): value is MailLanguage {
  return (MAIL_LANGUAGES as readonly string[]).includes(value);
}

export function MailLanguageSetting() {
  const { t } = useTranslation();
  const me = useMe();
  const update = useUpdateMailLanguage();
  const notify = useNotify();
  const helpId = useId();

  if (!me.data) {
    return me.isPending ? <Skeleton variant="rounded" height={56} sx={{ maxWidth: 340 }} /> : null;
  }

  const value = update.isPending && update.variables ? update.variables : me.data.mailLanguage;

  const change = (next: string) => {
    if (!isMailLanguage(next) || next === me.data.mailLanguage) return;
    update.mutate(next, { onSuccess: () => notify(t('settings.mailLanguage.saved')) });
  };

  const error = update.error
    ? isApiError(update.error, 400) && update.error.code === 'invalid_mail_language'
      ? t('settings.mailLanguage.invalid')
      : errorMessage(update.error, t('settings.mailLanguage.saveFailed'))
    : null;

  return (
    <Box>
      <Stack direction="row" spacing={1.5} sx={{ alignItems: 'center' }}>
        <TextField
          select
          size="small"
          label={t('settings.mailLanguage.label')}
          value={value}
          onChange={(e) => change(e.target.value)}
          disabled={update.isPending}
          slotProps={{
            htmlInput: { 'aria-describedby': helpId },
            select: { renderValue: (selected) => t(`common.language.names.${selected as MailLanguage}`) },
          }}
          sx={{ width: { xs: '100%', sm: 340 } }}
        >
          {MAIL_LANGUAGES.map((language) => (
            <MenuItem key={language} value={language} lang={language}>
              <ListItemIcon>{language === value ? <CheckIcon fontSize="small" /> : null}</ListItemIcon>
              <ListItemText>{t(`common.language.names.${language}`)}</ListItemText>
            </MenuItem>
          ))}
        </TextField>
        {update.isPending ? <CircularProgress size={18} aria-hidden /> : null}
      </Stack>
      <Typography id={helpId} variant="body2" color="text.secondary" sx={{ mt: 1, maxWidth: 560 }}>
        {t('settings.mailLanguage.help')}
      </Typography>
      {error ? (
        <Alert severity="error" sx={{ mt: 1.5, maxWidth: 560 }}>
          {error}
        </Alert>
      ) : null}
    </Box>
  );
}
