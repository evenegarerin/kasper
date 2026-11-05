import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import { errorMessage } from './errors';

export function QueryError({ error, onRetry, what }: { error: unknown; onRetry?: () => void; what: string }) {
  return (
    <Alert
      severity="error"
      action={
        onRetry ? (
          <Button color="inherit" size="small" onClick={onRetry}>
            Retry
          </Button>
        ) : undefined
      }
    >
      Could not load {what}. {errorMessage(error, '')}
    </Alert>
  );
}
