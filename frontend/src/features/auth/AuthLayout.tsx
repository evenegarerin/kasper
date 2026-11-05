import type { ReactNode } from 'react';
import { Link as RouterLink } from 'react-router';
import Box from '@mui/material/Box';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { Wordmark } from '../../components/Wordmark';
import { ColorModeToggle } from '../../theme/ColorModeToggle';
import { fonts, tokens } from '../../theme/theme';

interface AuthLayoutProps {
  title: string;
  subtitle?: ReactNode;
  children: ReactNode;
}

/** Split layout: a quiet ink panel with the promise, and the form on the working side. */
export function AuthLayout({ title, subtitle, children }: AuthLayoutProps) {
  return (
    <Box sx={{ minHeight: '100dvh', display: 'grid', gridTemplateColumns: { xs: '1fr', md: 'minmax(320px, 5fr) 7fr' } }}>
      <Box
        sx={{
          display: { xs: 'none', md: 'flex' },
          flexDirection: 'column',
          justifyContent: 'space-between',
          bgcolor: tokens.ink,
          color: tokens.nightText,
          p: 6,
        }}
      >
        <Box component={RouterLink} to="/" sx={{ color: 'inherit', textDecoration: 'none', alignSelf: 'flex-start' }} aria-label="Kasper home">
          <Wordmark />
        </Box>
        <Box>
          <Typography sx={{ fontSize: 34, fontWeight: 720, letterSpacing: '-0.025em', lineHeight: 1.08, maxWidth: 380 }}>
            Your last push was months ago. Kasper is still watching.
          </Typography>
          <Typography
            sx={{ mt: 3, fontFamily: fonts.mono, fontSize: 13, color: tokens.nightMuted, lineHeight: 1.8 }}
            aria-hidden="true"
          >
            pkg:npm/lodash@4.17.20
            <br />
            pkg:docker/node@18-alpine
            <br />
            <Box component="span" sx={{ color: tokens.lamp }}>
              node 18: end of life since 2025-04-30
            </Box>
          </Typography>
        </Box>
        <Typography variant="body2" sx={{ color: tokens.nightMuted }}>
          Only dependency metadata leaves your machine. Never source code.
        </Typography>
      </Box>

      <Stack sx={{ bgcolor: 'background.default' }}>
        <Stack direction="row" sx={{ justifyContent: 'space-between', alignItems: 'center', px: { xs: 2, sm: 4 }, py: 2 }}>
          <Box component={RouterLink} to="/" sx={{ color: 'text.primary', textDecoration: 'none', display: { md: 'none' } }} aria-label="Kasper home">
            <Wordmark size={20} />
          </Box>
          <Box sx={{ ml: 'auto' }}>
            <ColorModeToggle />
          </Box>
        </Stack>
        <Box component="main" sx={{ flexGrow: 1, display: 'flex', alignItems: 'center', justifyContent: 'center', px: 2, pb: 8 }}>
          <Box sx={{ width: '100%', maxWidth: 420 }}>
            <Typography variant="h4" component="h1" sx={{ mb: subtitle ? 1 : 3 }}>
              {title}
            </Typography>
            {subtitle ? (
              <Typography color="text.secondary" sx={{ mb: 3 }}>
                {subtitle}
              </Typography>
            ) : null}
            {children}
          </Box>
        </Box>
      </Stack>
    </Box>
  );
}
