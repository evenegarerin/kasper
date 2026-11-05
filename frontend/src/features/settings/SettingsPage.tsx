import Divider from '@mui/material/Divider';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { useMe } from '../../api/queries';
import { EmailsSection } from './EmailsSection';
import { NotificationsSection } from './NotificationsSection';
import { TokensSection } from './TokensSection';

export default function SettingsPage() {
  const me = useMe();
  return (
    <Stack spacing={4} sx={{ maxWidth: 960 }}>
      <Typography variant="h4" component="h1">
        Settings
      </Typography>
      <TokensSection />
      <Divider />
      {me.data ? <EmailsSection user={me.data} /> : null}
      <Divider />
      <NotificationsSection />
    </Stack>
  );
}
