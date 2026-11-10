import { Suspense, useState, type ReactNode } from 'react';
import { Link as RouterLink, Navigate, Outlet, useLocation, useNavigate } from 'react-router';
import { useQueryClient } from '@tanstack/react-query';
import AppBar from '@mui/material/AppBar';
import Avatar from '@mui/material/Avatar';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Container from '@mui/material/Container';
import Divider from '@mui/material/Divider';
import IconButton from '@mui/material/IconButton';
import LinearProgress from '@mui/material/LinearProgress';
import Link from '@mui/material/Link';
import ListItemIcon from '@mui/material/ListItemIcon';
import ListItemText from '@mui/material/ListItemText';
import Menu from '@mui/material/Menu';
import MenuItem from '@mui/material/MenuItem';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import FolderCopyOutlinedIcon from '@mui/icons-material/FolderCopyOutlined';
import KeyboardArrowDownIcon from '@mui/icons-material/KeyboardArrowDown';
import LogoutIcon from '@mui/icons-material/Logout';
import MenuIcon from '@mui/icons-material/Menu';
import SettingsOutlinedIcon from '@mui/icons-material/SettingsOutlined';
import { useTranslation } from 'react-i18next';
import { isApiError, refreshCsrf } from '../../api/client';
import { authApi } from '../../api/endpoints';
import { useMe } from '../../api/queries';
import { QueryError } from '../../components/QueryState';
import { Wordmark } from '../../components/Wordmark';
import { visuallyHidden } from '../../components/a11y';
import { LanguageSwitcher } from '../../i18n/LanguageSwitcher';
import { ColorModeToggle } from '../../theme/ColorModeToggle';
import { PAGE_MAX_WIDTH } from '../../theme/theme';

const HEADER_HEIGHT = 60;
/** Horizontal page padding; the header and main column share it so edges line up. */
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
    <Stack component="nav" aria-label={t('app.nav.main')} direction="row" spacing={0.5} sx={{ display: { xs: 'none', sm: 'flex' }, alignSelf: 'stretch' }}>
      {NAV_ITEMS.map((item) => {
        const active = item.isActive(pathname);
        return (
          <Button
            key={item.to}
            component={RouterLink}
            to={item.to}
            aria-current={active ? 'page' : undefined}
            startIcon={item.icon}
            sx={{
              position: 'relative',
              alignSelf: 'center',
              color: active ? 'text.primary' : 'text.secondary',
              px: 1.5,
              '& .MuiButton-startIcon': { opacity: active ? 1 : 0.8 },
              '&:hover': { color: 'text.primary', bgcolor: 'action.hover' },
              // Active indicator: a bar on the header's bottom edge, primary (ink / lamp).
              '&::after': {
                content: '""',
                position: 'absolute',
                left: 12,
                right: 12,
                bottom: `calc(-1 * (${HEADER_HEIGHT}px - 36px) / 2 - 1px)`,
                height: 3,
                borderRadius: '3px 3px 0 0',
                bgcolor: 'primary.main',
                transform: active ? 'scaleX(1)' : 'scaleX(0)',
                transition: 'transform 180ms ease-out',
              },
            }}
          >
            {t(`app.nav.${item.labelKey}`)}
          </Button>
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

function UserMenu({ email }: { email: string }) {
  const { t } = useTranslation();
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const [pending, setPending] = useState(false);
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const initial = email.charAt(0).toUpperCase() || '?';

  const logout = async () => {
    setPending(true);
    try {
      await authApi.logout();
    } catch {
      // Even if the server call fails, drop local state; the session cookie expires on its own.
    }
    await refreshCsrf().catch(() => undefined);
    queryClient.clear();
    navigate('/', { replace: true });
  };

  const avatar = (size: number) => (
    <Avatar
      sx={{
        width: size,
        height: size,
        fontSize: size * 0.45,
        bgcolor: 'primary.main',
        color: 'primary.contrastText',
      }}
    >
      {initial}
    </Avatar>
  );

  return (
    <>
      <Button
        aria-label={t('app.account.menu')}
        aria-controls={anchor ? 'account-menu' : undefined}
        aria-haspopup="true"
        aria-expanded={anchor ? 'true' : undefined}
        onClick={(e) => setAnchor(e.currentTarget)}
        color="inherit"
        endIcon={<KeyboardArrowDownIcon />}
        sx={{ minWidth: 0, px: { xs: 0.5, md: 1 }, gap: 0.5, minHeight: 44, '& .MuiButton-endIcon': { ml: 0, display: { xs: 'none', md: 'inherit' } } }}
      >
        {avatar(30)}
        <Typography
          component="span"
          variant="body2"
          noWrap
          sx={{ display: { xs: 'none', md: 'block' }, maxWidth: 200, ml: 0.75, color: 'text.secondary', fontWeight: 560 }}
        >
          {email}
        </Typography>
      </Button>
      <Menu
        id="account-menu"
        anchorEl={anchor}
        open={anchor !== null}
        onClose={() => setAnchor(null)}
        anchorOrigin={{ vertical: 'bottom', horizontal: 'right' }}
        transformOrigin={{ vertical: 'top', horizontal: 'right' }}
        slotProps={{ paper: { sx: { mt: 1, width: 280, maxWidth: 'calc(100vw - 24px)' } } }}
      >
        <Stack direction="row" spacing={1.5} sx={{ px: 1.5, py: 1.25, alignItems: 'center' }}>
          {avatar(36)}
          <Box sx={{ minWidth: 0 }}>
            <Typography variant="caption" color="text.secondary" sx={{ display: 'block' }}>
              {t('app.account.signedInAs')}
            </Typography>
            <Typography variant="body2" noWrap title={email} sx={{ fontWeight: 620 }}>
              {email}
            </Typography>
          </Box>
        </Stack>
        <Divider sx={{ my: 0.5 }} />
        <MenuItem component={RouterLink} to="/app/settings" onClick={() => setAnchor(null)}>
          <ListItemIcon>
            <SettingsOutlinedIcon fontSize="small" />
          </ListItemIcon>
          <ListItemText>{t('app.account.settings')}</ListItemText>
        </MenuItem>
        <MenuItem onClick={logout} disabled={pending}>
          <ListItemIcon>
            <LogoutIcon fontSize="small" />
          </ListItemIcon>
          <ListItemText>{t('app.account.logout')}</ListItemText>
        </MenuItem>
      </Menu>
    </>
  );
}

/** Shell for the logged-in app. Redirects to /login when `GET /api/me` answers 401. */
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
      <AppBar
        position="sticky"
        color="inherit"
        elevation={0}
        sx={{
          borderBottom: 1,
          borderColor: 'divider',
          bgcolor: 'rgb(var(--mui-palette-background-paperChannel) / 0.82)',
          backdropFilter: 'saturate(1.4) blur(12px)',
          // The lamp: a thin lit edge along the top of the app.
          '&::before': {
            content: '""',
            position: 'absolute',
            inset: '0 0 auto 0',
            height: 2,
            bgcolor: 'lamp.main',
          },
        }}
      >
        <Stack
          direction="row"
          sx={{
            height: HEADER_HEIGHT,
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
            to="/app"
            aria-label={t('app.home')}
            sx={{ color: 'text.primary', textDecoration: 'none', display: 'inline-flex', mr: { sm: 1 }, borderRadius: 1 }}
          >
            <Wordmark size={20} />
          </Box>
          <DesktopNav pathname={location.pathname} />
          <Box sx={{ flexGrow: 1 }} />
          <Box sx={{ color: 'text.secondary', display: 'flex', alignItems: 'center', gap: 0.5 }}>
            <LanguageSwitcher />
            <ColorModeToggle />
          </Box>
          <UserMenu email={me.data.email} />
        </Stack>
      </AppBar>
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
