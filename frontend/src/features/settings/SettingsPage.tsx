import { useCallback, useEffect, useMemo, useRef, useState, type ReactElement } from 'react';
import { Link as RouterLink, useSearchParams } from 'react-router';
import Box from '@mui/material/Box';
import List from '@mui/material/List';
import ListItemButton from '@mui/material/ListItemButton';
import ListItemIcon from '@mui/material/ListItemIcon';
import ListItemText from '@mui/material/ListItemText';
import Stack from '@mui/material/Stack';
import Tab from '@mui/material/Tab';
import Tabs from '@mui/material/Tabs';
import ManageAccountsOutlinedIcon from '@mui/icons-material/ManageAccountsOutlined';
import KeyOutlinedIcon from '@mui/icons-material/KeyOutlined';
import MailOutlinedIcon from '@mui/icons-material/MailOutlined';
import NotificationsNoneOutlinedIcon from '@mui/icons-material/NotificationsNoneOutlined';
import useMediaQuery from '@mui/material/useMediaQuery';
import type { Theme } from '@mui/material/styles';
import { useMe } from '../../api/queries';
import { CardsSkeleton } from '../../components/Skeletons';
import { PageHeader } from '../../components/PageHeader';
import { AccountSection } from './AccountSection';
import { EmailsSection } from './EmailsSection';
import { NotificationsSection } from './NotificationsSection';
import { TokensSection } from './TokensSection';
import { SettingsSearch } from './SettingsSearch';
import { DEFAULT_SECTION, isSettingsSection, SECTION_PARAM, SETTINGS_SECTIONS, type SettingsEntry, type SettingsSectionId } from './settingsIndex';
import { SettingsTargetContext, type SettingJump, type SettingsTargetState } from './settingsTarget';
import { useTranslation } from 'react-i18next';

const HIGHLIGHT_MS = 2400;

const SECTION_ICONS: Record<SettingsSectionId, ReactElement> = {
  tokens: <KeyOutlinedIcon />,
  emails: <MailOutlinedIcon />,
  notifications: <NotificationsNoneOutlinedIcon />,
  account: <ManageAccountsOutlinedIcon />,
};

const SECTION_PANEL_ID = 'settings-panel';

const sectionTabId = (id: SettingsSectionId) => `settings-tab-${id}`;

const sectionSearch = (id: SettingsSectionId) => `?${new URLSearchParams({ [SECTION_PARAM]: id }).toString()}`;

function SectionNav({ active, onNavigate }: { active: SettingsSectionId; onNavigate: () => void }) {
  const { t } = useTranslation();
  return (
    <Box component="nav" aria-label={t('settings.page.nav')} sx={{ position: 'sticky', top: 88, alignSelf: 'start' }}>
      <List disablePadding dense>
        {SETTINGS_SECTIONS.map((id) => (
          <ListItemButton
            key={id}
            component={RouterLink}
            to={{ search: sectionSearch(id) }}
            onClick={onNavigate}
            selected={active === id}
            aria-current={active === id ? 'page' : undefined}
            sx={{
              borderRadius: 1.5,
              mb: 0.25,
              color: 'text.secondary',
              transition: 'background-color 150ms ease-out, color 150ms ease-out',
              '&:hover, &.Mui-selected': { color: 'text.primary' },
            }}
          >
            <ListItemIcon sx={{ minWidth: 32, color: 'inherit', '& svg': { fontSize: 18 } }}>{SECTION_ICONS[id]}</ListItemIcon>
            <ListItemText primary={t(`settings.sections.${id}`)} slotProps={{ primary: { sx: { fontWeight: 600, fontSize: 14.5 } } }} />
          </ListItemButton>
        ))}
      </List>
    </Box>
  );
}

function SectionTabs({ active, onSelect }: { active: SettingsSectionId; onSelect: (id: SettingsSectionId) => void }) {
  const { t } = useTranslation();
  return (
    <Tabs
      value={active}
      onChange={(_event, value: SettingsSectionId) => onSelect(value)}
      variant="scrollable"
      scrollButtons="auto"
      allowScrollButtonsMobile
      aria-label={t('settings.page.nav')}
      sx={{ borderBottom: 1, borderColor: 'divider', minHeight: 44 }}
    >
      {SETTINGS_SECTIONS.map((id) => (
        <Tab
          key={id}
          value={id}
          id={sectionTabId(id)}
          aria-controls={SECTION_PANEL_ID}
          icon={SECTION_ICONS[id]}
          iconPosition="start"
          label={t(`settings.sections.${id}`)}
          sx={{ minHeight: 44, textTransform: 'none', fontWeight: 600, '& svg': { fontSize: 18 } }}
        />
      ))}
    </Tabs>
  );
}

function ActiveSection({ section }: { section: SettingsSectionId }) {
  const { t } = useTranslation();
  const me = useMe();
  switch (section) {
    case 'tokens':
      return <TokensSection />;
    case 'emails':
      return me.data ? (
        <EmailsSection user={me.data} />
      ) : me.isPending ? (
        <CardsSkeleton count={1} variant="section" label={t('settings.page.loadingEmails')} />
      ) : null;
    case 'notifications':
      return <NotificationsSection />;
    case 'account':
      return <AccountSection />;
  }
}

export default function SettingsPage() {
  const { t } = useTranslation();
  const [searchParams, setSearchParams] = useSearchParams();
  const param = searchParams.get(SECTION_PARAM);
  const section = isSettingsSection(param) ? param : DEFAULT_SECTION;
  const navVisible = useMediaQuery((theme: Theme) => theme.breakpoints.up('lg'), { noSsr: true });
  const [jump, setJump] = useState<SettingJump | null>(null);
  const [highlighted, setHighlighted] = useState<string | null>(null);
  const [shownSection, setShownSection] = useState(section);
  if (shownSection !== section) {
    setShownSection(section);
    if (jump && jump.section !== section) setJump(null);
  }
  const nonce = useRef(0);
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);

  useEffect(() => () => clearTimeout(timer.current), []);

  const clearTarget = useCallback(() => {
    clearTimeout(timer.current);
    setJump(null);
    setHighlighted(null);
  }, []);

  const selectSection = useCallback(
    (next: SettingsSectionId) => {
      clearTarget();
      if (next === section) return;
      setSearchParams(
        (prev) => {
          const params = new URLSearchParams(prev);
          params.set(SECTION_PARAM, next);
          return params;
        },
        { preventScrollReset: true },
      );
    },
    [clearTarget, section, setSearchParams],
  );

  const jumpTo = useCallback(
    (entry: SettingsEntry) => {
      selectSection(entry.section);
      nonce.current += 1;
      setJump({ id: entry.id, section: entry.section, nonce: nonce.current });
    },
    [selectSection],
  );

  const reached = useCallback((done: SettingJump) => {
    setJump((current) => (current?.nonce === done.nonce ? null : current));
    setHighlighted(done.id);
    clearTimeout(timer.current);
    timer.current = setTimeout(() => setHighlighted(null), HIGHLIGHT_MS);
  }, []);

  const target = useMemo<SettingsTargetState>(() => ({ jump, highlighted, reached }), [jump, highlighted, reached]);

  return (
    <Stack spacing={3}>
      <PageHeader title={t('settings.page.title')} subtitle={t('settings.page.subtitle')} />
      <Box sx={{ display: 'grid', gridTemplateColumns: { xs: 'minmax(0, 1fr)', lg: '220px minmax(0, 1fr)' }, gap: { xs: 2.5, lg: 4 } }}>
        {navVisible ? <SectionNav active={section} onNavigate={clearTarget} /> : null}
        <Stack spacing={2.5} sx={{ minWidth: 0 }}>
          <Box role="search">
            <SettingsSearch onSelect={jumpTo} />
          </Box>
          {navVisible ? null : <SectionTabs active={section} onSelect={selectSection} />}
          <Box {...(navVisible ? {} : { role: 'tabpanel', id: SECTION_PANEL_ID, 'aria-labelledby': sectionTabId(section) })}>
            <SettingsTargetContext value={target}>
              <ActiveSection section={section} />
            </SettingsTargetContext>
          </Box>
        </Stack>
      </Box>
    </Stack>
  );
}
