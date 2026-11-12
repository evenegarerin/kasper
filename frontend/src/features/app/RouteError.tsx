import { Link as RouterLink, useRouteError } from 'react-router';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import Container from '@mui/material/Container';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { errorMessage } from '../../components/errors';

export function RouteError() {
  const { t } = useTranslation();
  const error = useRouteError();
  const detail = isApiError(error) ? errorMessage(error) : null;
  return (
    <Container maxWidth="sm" sx={{ py: 12 }}>
      <Stack spacing={3}>
        <Typography variant="h3" component="h1">
          {t('app.crashed.title')}
        </Typography>
        <Typography color="text.secondary">{t('app.crashed.body')}</Typography>
        {detail ? <Alert severity="error">{detail}</Alert> : null}
        <Stack direction="row" spacing={2}>
          <Button variant="contained" onClick={() => window.location.reload()}>
            {t('app.crashed.reload')}
          </Button>
          <Button component={RouterLink} to="/">
            {t('app.crashed.home')}
          </Button>
        </Stack>
      </Stack>
    </Container>
  );
}
