import Box from '@mui/material/Box';
import List from '@mui/material/List';
import ListItemButton from '@mui/material/ListItemButton';
import ListItemIcon from '@mui/material/ListItemIcon';
import ListItemText from '@mui/material/ListItemText';
import Stack from '@mui/material/Stack';
import KeyOutlinedIcon from '@mui/icons-material/KeyOutlined';
import MailOutlinedIcon from '@mui/icons-material/MailOutlined';
import NotificationsNoneOutlinedIcon from '@mui/icons-material/NotificationsNoneOutlined';
import useMediaQuery from '@mui/material/useMediaQuery';
import type { Theme } from '@mui/material/styles';
import { useMe } from '../../api/queries';
import { CardsSkeleton } from '../../components/Skeletons';
import { PageHeader } from '../../components/PageHeader';
import { useScrollSpy } from '../../components/useScrollSpy';
import { EmailsSection } from './EmailsSection';
import { NotificationsSection } from './NotificationsSection';
import { TokensSection } from './TokensSection';
import { useTranslation } from 'react-i18next';

/** Matches `scrollMarginTop` in SettingsSection: the sticky app header plus breathing room. */
const SECTION_OFFSET = 84;

const SECTIONS = [
  { id: 'tokens', icon: <KeyOutlinedIcon /> },
  { id: 'emails', icon: <MailOutlinedIcon /> },
  { id: 'notifications', icon: <NotificationsNoneOutlinedIcon /> },
] as const;
const SECTION_IDS = SECTIONS.map((s) => s.id);

/** In-page section links, shown as a sticky column next to the sections at lg+. The section in view is highlighted. */
function SectionNav({ active }: { active?: string }) {
  const { t } = useTranslation();
  return (
    <Box component="nav" aria-label={t('settings.page.nav')} sx={{ display: { xs: 'none', lg: 'block' }, position: 'sticky', top: 88, alignSelf: 'start' }}>
      <List disablePadding dense>
        {SECTIONS.map((s) => (
          <ListItemButton
            key={s.id}
            component="a"
            href={`#${s.id}`}
            selected={active === s.id}
            aria-current={active === s.id ? 'location' : undefined}
            sx={{
              borderRadius: 1.5,
              mb: 0.25,
              color: 'text.secondary',
              transition: 'background-color 150ms ease-out, color 150ms ease-out',
              '&:hover, &.Mui-selected': { color: 'text.primary' },
            }}
          >
            <ListItemIcon sx={{ minWidth: 32, color: 'inherit', '& svg': { fontSize: 18 } }}>{s.icon}</ListItemIcon>
            <ListItemText primary={t(`settings.sections.${s.id}`)} slotProps={{ primary: { sx: { fontWeight: 600, fontSize: 14.5 } } }} />
          </ListItemButton>
        ))}
      </List>
    </Box>
  );
}

export default function SettingsPage() {
  const { t } = useTranslation();
  const me = useMe();
  const navVisible = useMediaQuery((theme: Theme) => theme.breakpoints.up('lg'));
  // The emails section mounts once /me has loaded, so observe again then.
  const active = useScrollSpy(SECTION_IDS, { offset: SECTION_OFFSET, enabled: navVisible, refreshKey: Boolean(me.data) });
  return (
    <Stack spacing={3}>
      <PageHeader title={t('settings.page.title')} subtitle={t('settings.page.subtitle')} />
      <Box sx={{ display: 'grid', gridTemplateColumns: { xs: 'minmax(0, 1fr)', lg: '220px minmax(0, 1fr)' }, gap: { xs: 3, lg: 4 } }}>
        <SectionNav active={active} />
        <Stack spacing={3} sx={{ minWidth: 0 }}>
          <TokensSection />
          {me.data ? (
            <EmailsSection user={me.data} />
          ) : me.isPending ? (
            <CardsSkeleton count={1} variant="section" label={t('settings.page.loadingEmails')} />
          ) : null}
          <NotificationsSection />
        </Stack>
      </Box>
    </Stack>
  );
}
