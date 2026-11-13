import { Suspense, useState, type ReactNode } from 'react';
import { Link as RouterLink, Navigate, Outlet, useLocation } from 'react-router';
import Box from '@mui/material/Box';
import Container from '@mui/material/Container';
import IconButton from '@mui/material/IconButton';
import LinearProgress from '@mui/material/LinearProgress';
import Link from '@mui/material/Link';
import ListItemIcon from '@mui/material/ListItemIcon';
import Menu from '@mui/material/Menu';
import MenuItem from '@mui/material/MenuItem';
import Stack from '@mui/material/Stack';
import FolderCopyOutlinedIcon from '@mui/icons-material/FolderCopyOutlined';
import MenuIcon from '@mui/icons-material/Menu';
import SettingsOutlinedIcon from '@mui/icons-material/SettingsOutlined';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useMe } from '../../api/queries';
import { QueryError } from '../../components/QueryState';
import { Wordmark } from '../../components/Wordmark';
import { visuallyHidden } from '../../components/a11y';
import { LanguageSwitcher } from '../../i18n/LanguageSwitcher';
import { ColorModeToggle } from '../../theme/ColorModeToggle';
import { AccountMenu } from './AccountMenu';
import { chromeHeaderSx, navLinkSx, WORDMARK_SIZE } from '../../theme/chrome';
import { PAGE_MAX_WIDTH } from '../../theme/theme';

const PAGE_PX = { xs: 2, sm: 3, md: 4 } as const;

interface NavItem {
  to: string;
  labelKey: 'repositories' | 'settings';
  icon: ReactNode;
  isActive: (pathname: string) => boolean;
}

const NAV_ITEMS: NavItem[] = [
  {
    to: '/app',
    labelKey: 'repositories',
    icon: <FolderCopyOutlinedIcon fontSize="small" />,
    isActive: (p) => p === '/app' || p === '/app/' || p.startsWith('/app/repos'),
  },
  {
    to: '/app/settings',
    labelKey: 'settings',
    icon: <SettingsOutlinedIcon fontSize="small" />,
    isActive: (p) => p.startsWith('/app/settings'),
  },
];

function DesktopNav({ pathname }: { pathname: string }) {
  const { t } = useTranslation();
  return (
    <Stack component="nav" aria-label={t('app.nav.main')} direction="row" spacing={3} sx={{ display: { xs: 'none', sm: 'flex' }, ml: { sm: 1, md: 3 } }}>
      {NAV_ITEMS.map((item) => {
        const active = item.isActive(pathname);
        return (
          <Link
            key={item.to}
            component={RouterLink}
            to={item.to}
            aria-current={active ? 'page' : undefined}
            sx={navLinkSx}
          >
            {t(`app.nav.${item.labelKey}`)}
          </Link>
        );
      })}
    </Stack>
  );
}

function MobileNav({ pathname }: { pathname: string }) {
  const { t } = useTranslation();
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  return (
    <Box component="nav" aria-label={t('app.nav.main')} sx={{ display: { xs: 'block', sm: 'none' }, ml: -1 }}>
      <IconButton
        aria-label={t('app.nav.open')}
        aria-controls={anchor ? 'main-nav-menu' : undefined}
        aria-haspopup="true"
        aria-expanded={anchor ? 'true' : undefined}
        onClick={(e) => setAnchor(e.currentTarget)}
        color="inherit"
        sx={{ width: 44, height: 44 }}
      >
        <MenuIcon />
      </IconButton>
      <Menu
        id="main-nav-menu"
        anchorEl={anchor}
        open={anchor !== null}
        onClose={() => setAnchor(null)}
        slotProps={{ paper: { sx: { minWidth: 220 } } }}
      >
        {NAV_ITEMS.map((item) => {
          const active = item.isActive(pathname);
          return (
            <MenuItem
              key={item.to}
              component={RouterLink}
              to={item.to}
              selected={active}
              aria-current={active ? 'page' : undefined}
              onClick={() => setAnchor(null)}
              sx={{ minHeight: 44 }}
            >
              <ListItemIcon>{item.icon}</ListItemIcon>
              {t(`app.nav.${item.labelKey}`)}
            </MenuItem>
          );
        })}
      </Menu>
    </Box>
  );
}

export function AppLayout() {
  const { t } = useTranslation();
  const me = useMe();
  const location = useLocation();

  if (me.isPending) {
    return <LinearProgress aria-label={t('app.loadingAccount')} />;
  }
  if (me.isError) {
    if (isApiError(me.error, 401)) {
      return <Navigate to="/login" replace state={{ from: `${location.pathname}${location.search}` }} />;
    }
    return (
      <Container maxWidth="sm" sx={{ py: 8 }}>
        <QueryError error={me.error} what={t('app.yourAccount')} onRetry={() => void me.refetch()} />
      </Container>
    );
  }

  return (
    <Box sx={{ minHeight: '100dvh', bgcolor: 'background.default', display: 'flex', flexDirection: 'column' }}>
      <Link
        href="#main"
        sx={{
          ...visuallyHidden,
          '&:focus': {
            position: 'fixed',
            top: 8,
            left: 8,
            width: 'auto',
            height: 'auto',
            clip: 'auto',
            clipPath: 'none',
            zIndex: 'tooltip',
            px: 2,
            py: 1,
            borderRadius: 1,
            bgcolor: 'background.paper',
            boxShadow: 3,
          },
        }}
      >
        {t('app.skipToContent')}
      </Link>
      <Box component="header" sx={chromeHeaderSx}>
        <Stack
          direction="row"
          sx={{
            height: '100%',
            alignItems: 'center',
            gap: { xs: 0.5, sm: 2 },
            width: '100%',
            maxWidth: PAGE_MAX_WIDTH,
            mx: 'auto',
            px: PAGE_PX,
          }}
        >
          <MobileNav pathname={location.pathname} />
          <Box
            component={RouterLink}
            to="/"
            aria-label={t('app.home')}
            sx={{ color: 'text.primary', textDecoration: 'none', display: 'inline-flex', borderRadius: 1 }}
          >
            <Wordmark size={WORDMARK_SIZE} />
          </Box>
          <DesktopNav pathname={location.pathname} />
          <Box sx={{ flexGrow: 1 }} />
          <Stack direction="row" sx={{ alignItems: 'center', gap: 0.5 }}>
            <LanguageSwitcher />
            <ColorModeToggle />
          </Stack>
          <AccountMenu email={me.data.email} />
        </Stack>
      </Box>
      <Box
        component="main"
        id="main"
        tabIndex={-1}
        sx={{
          flex: 1,
          width: '100%',
          maxWidth: PAGE_MAX_WIDTH,
          mx: 'auto',
          px: PAGE_PX,
          py: { xs: 3, md: 5 },
          minWidth: 0,
          position: 'relative',
          overflowX: 'clip',
          '&:focus': { outline: 'none' },
        }}
      >
        <Suspense fallback={<LinearProgress aria-label={t('app.loadingPage')} />}>
          <Outlet />
        </Suspense>
      </Box>
    </Box>
  );
}
