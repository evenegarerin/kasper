import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import { errorMessage } from './errors';
import { useTranslation } from 'react-i18next';

export function QueryError({ error, onRetry, what }: { error: unknown; onRetry?: () => void; what: string }) {
  const { t } = useTranslation();
  return (
    <Alert
      severity="error"
      action={
        onRetry ? (
          <Button color="inherit" size="small" onClick={onRetry}>
            {t('common.actions.retry')}
          </Button>
        ) : undefined
      }
    >
      {t('common.queryError', { what })} {errorMessage(error, '')}
    </Alert>
  );
}
