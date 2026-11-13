import { useId, useState, type MouseEvent, type ReactNode } from 'react';
import { Link as RouterLink, useLocation, useNavigate } from 'react-router';
import { useQueryClient } from '@tanstack/react-query';
import Avatar from '@mui/material/Avatar';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Divider from '@mui/material/Divider';
import ListItemIcon from '@mui/material/ListItemIcon';
import ListItemText from '@mui/material/ListItemText';
import Menu from '@mui/material/Menu';
import MenuItem from '@mui/material/MenuItem';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import FolderCopyOutlinedIcon from '@mui/icons-material/FolderCopyOutlined';
import KeyboardArrowDownIcon from '@mui/icons-material/KeyboardArrowDown';
import LogoutIcon from '@mui/icons-material/Logout';
import SettingsOutlinedIcon from '@mui/icons-material/SettingsOutlined';
import { useTranslation } from 'react-i18next';
import { refreshCsrf } from '../../api/client';
import { authApi } from '../../api/endpoints';
import { queryKeys } from '../../api/queries';

export interface AccountMenuTriggerProps {
  onClick: (event: MouseEvent<HTMLElement>) => void;
  'aria-controls': string | undefined;
  'aria-haspopup': 'true';
  'aria-expanded': 'true' | undefined;
}

interface AccountMenuProps {
  email: string;
  trigger?: (props: AccountMenuTriggerProps) => ReactNode;
}

export function AccountMenu({ email, trigger }: AccountMenuProps) {
  const { t } = useTranslation();
  const menuId = useId();
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const [pending, setPending] = useState(false);
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const initial = email.charAt(0).toUpperCase() || '?';

  const logout = async () => {
    setPending(true);
    await authApi.logout().catch(() => undefined);
    await refreshCsrf().catch(() => undefined);
    if (pathname === '/') {
      setAnchor(null);
      queryClient.removeQueries({ predicate: (query) => query.queryKey[0] !== queryKeys.me[0] });
      await queryClient.resetQueries({ queryKey: queryKeys.me });
      return;
    }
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

  const triggerProps: AccountMenuTriggerProps = {
    onClick: (event) => setAnchor(event.currentTarget),
    'aria-controls': anchor ? menuId : undefined,
    'aria-haspopup': 'true',
    'aria-expanded': anchor ? 'true' : undefined,
  };

  return (
    <>
      {trigger ? (
        trigger(triggerProps)
      ) : (
        <Button
          {...triggerProps}
          aria-label={t('app.account.menu')}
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
      )}
      <Menu
        id={menuId}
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
        <MenuItem component={RouterLink} to="/app" onClick={() => setAnchor(null)}>
          <ListItemIcon>
            <FolderCopyOutlinedIcon fontSize="small" />
          </ListItemIcon>
          <ListItemText>{t('app.account.repositories')}</ListItemText>
        </MenuItem>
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
