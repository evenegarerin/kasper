import { Suspense, useState } from 'react';
import { Link as RouterLink, Navigate, NavLink, Outlet, useLocation, useNavigate } from 'react-router';
import { useQueryClient } from '@tanstack/react-query';
import AppBar from '@mui/material/AppBar';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Container from '@mui/material/Container';
import Divider from '@mui/material/Divider';
import IconButton from '@mui/material/IconButton';
import LinearProgress from '@mui/material/LinearProgress';
import ListItemIcon from '@mui/material/ListItemIcon';
import Menu from '@mui/material/Menu';
import MenuItem from '@mui/material/MenuItem';
import Stack from '@mui/material/Stack';
import Toolbar from '@mui/material/Toolbar';
import Typography from '@mui/material/Typography';
import AccountCircleOutlinedIcon from '@mui/icons-material/AccountCircleOutlined';
import LogoutIcon from '@mui/icons-material/Logout';
import { isApiError, refreshCsrf } from '../../api/client';
import { authApi } from '../../api/endpoints';
import { useMe } from '../../api/queries';
import { QueryError } from '../../components/QueryState';
import { Wordmark } from '../../components/Wordmark';
import { ColorModeToggle } from '../../theme/ColorModeToggle';

const navLinkSx = {
  color: 'text.secondary',
  px: 1.5,
  minHeight: 40,
  '&.active': { color: 'text.primary', bgcolor: 'action.selected' },
} as const;

function UserMenu({ email }: { email: string }) {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const [pending, setPending] = useState(false);
  const queryClient = useQueryClient();
  const navigate = useNavigate();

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

  return (
    <>
      <IconButton
        aria-label="Account menu"
        aria-controls={anchor ? 'account-menu' : undefined}
        aria-haspopup="true"
        aria-expanded={anchor ? 'true' : undefined}
        onClick={(e) => setAnchor(e.currentTarget)}
        color="inherit"
      >
        <AccountCircleOutlinedIcon />
      </IconButton>
      <Menu id="account-menu" anchorEl={anchor} open={anchor !== null} onClose={() => setAnchor(null)}>
        <Box sx={{ px: 2, py: 1 }}>
          <Typography variant="caption" color="text.secondary">
            Signed in as
          </Typography>
          <Typography variant="body2" sx={{ fontWeight: 600 }}>
            {email}
          </Typography>
        </Box>
        <Divider />
        <MenuItem onClick={logout} disabled={pending}>
          <ListItemIcon>
            <LogoutIcon fontSize="small" />
          </ListItemIcon>
          Log out
        </MenuItem>
      </Menu>
    </>
  );
}

/** Shell for the logged-in app. Redirects to /login when `GET /api/me` answers 401. */
export function AppLayout() {
  const me = useMe();
  const location = useLocation();

  if (me.isPending) {
    return <LinearProgress aria-label="Loading your account" />;
  }
  if (me.isError) {
    if (isApiError(me.error, 401)) {
      return <Navigate to="/login" replace state={{ from: `${location.pathname}${location.search}` }} />;
    }
    return (
      <Container maxWidth="sm" sx={{ py: 8 }}>
        <QueryError error={me.error} what="your account" onRetry={() => void me.refetch()} />
      </Container>
    );
  }

  return (
    <Box sx={{ minHeight: '100dvh', bgcolor: 'background.default' }}>
      <AppBar position="sticky" color="inherit" elevation={0} sx={{ borderBottom: 1, borderColor: 'divider', bgcolor: 'background.paper' }}>
        <Toolbar sx={{ gap: { xs: 1, sm: 3 } }}>
          <Box component={RouterLink} to="/app" sx={{ color: 'text.primary', textDecoration: 'none', display: 'inline-flex' }} aria-label="Kasper, repositories">
            <Wordmark size={20} />
          </Box>
          <Stack component="nav" aria-label="Main" direction="row" spacing={0.5} sx={{ flexGrow: 1 }}>
            <Button component={NavLink} to="/app" end sx={navLinkSx}>
              Repositories
            </Button>
            <Button component={NavLink} to="/app/settings" sx={navLinkSx}>
              Settings
            </Button>
          </Stack>
          <ColorModeToggle />
          <UserMenu email={me.data.email} />
        </Toolbar>
      </AppBar>
      <Container component="main" maxWidth="xl" sx={{ py: { xs: 3, md: 4 } }}>
        <Suspense fallback={<LinearProgress aria-label="Loading page" />}>
          <Outlet />
        </Suspense>
      </Container>
    </Box>
  );
}
