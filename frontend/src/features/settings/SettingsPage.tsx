import Box from '@mui/material/Box';
import List from '@mui/material/List';
import ListItemButton from '@mui/material/ListItemButton';
import ListItemIcon from '@mui/material/ListItemIcon';
import ListItemText from '@mui/material/ListItemText';
import Stack from '@mui/material/Stack';
import KeyOutlinedIcon from '@mui/icons-material/KeyOutlined';
import MailOutlinedIcon from '@mui/icons-material/MailOutlined';
import NotificationsNoneOutlinedIcon from '@mui/icons-material/NotificationsNoneOutlined';
import { useMe } from '../../api/queries';
import { CardsSkeleton } from '../../components/Skeletons';
import { PageHeader } from '../../components/PageHeader';
import { EmailsSection } from './EmailsSection';
import { NotificationsSection } from './NotificationsSection';
import { TokensSection } from './TokensSection';

const SECTIONS = [
  { id: 'tokens', label: 'API tokens', icon: <KeyOutlinedIcon /> },
  { id: 'emails', label: 'Email addresses', icon: <MailOutlinedIcon /> },
  { id: 'notifications', label: 'Notifications', icon: <NotificationsNoneOutlinedIcon /> },
];

/** In-page section links, shown as a sticky column next to the sections at lg+. */
function SectionNav() {
  return (
    <Box component="nav" aria-label="Settings sections" sx={{ display: { xs: 'none', lg: 'block' }, position: 'sticky', top: 88, alignSelf: 'start' }}>
      <List disablePadding dense>
        {SECTIONS.map((s) => (
          <ListItemButton key={s.id} component="a" href={`#${s.id}`} sx={{ borderRadius: 1.5, mb: 0.25, color: 'text.secondary', '&:hover': { color: 'text.primary' } }}>
            <ListItemIcon sx={{ minWidth: 32, color: 'inherit', '& svg': { fontSize: 18 } }}>{s.icon}</ListItemIcon>
            <ListItemText primary={s.label} slotProps={{ primary: { sx: { fontWeight: 600, fontSize: 14.5 } } }} />
          </ListItemButton>
        ))}
      </List>
    </Box>
  );
}

export default function SettingsPage() {
  const me = useMe();
  return (
    <Stack spacing={3}>
      <PageHeader title="Settings" subtitle="Tokens for the pre-push hook, the addresses your pushes come from, and when Kasper emails you." />
      <Box sx={{ display: 'grid', gridTemplateColumns: { xs: 'minmax(0, 1fr)', lg: '220px minmax(0, 1fr)' }, gap: { xs: 3, lg: 4 } }}>
        <SectionNav />
        <Stack spacing={3} sx={{ minWidth: 0 }}>
          <TokensSection />
          {me.data ? (
            <EmailsSection user={me.data} />
          ) : me.isPending ? (
            <CardsSkeleton count={1} variant="section" label="Loading email addresses" />
          ) : null}
          <NotificationsSection />
        </Stack>
      </Box>
    </Stack>
  );
}
