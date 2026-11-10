import { Link as RouterLink } from 'react-router';
import Button from '@mui/material/Button';
import Container from '@mui/material/Container';
import Typography from '@mui/material/Typography';
import { useTranslation } from 'react-i18next';

export function NotFoundPage() {
  const { t } = useTranslation();
  return (
    <Container maxWidth="sm" sx={{ py: 12 }}>
      <Typography variant="h3" component="h1" gutterBottom>
        {t('app.notFound.title')}
      </Typography>
      <Typography color="text.secondary" sx={{ mb: 3 }}>
        {t('app.notFound.body')}
      </Typography>
      <Button component={RouterLink} to="/" variant="contained">
        {t('app.notFound.home')}
      </Button>
    </Container>
  );
}
