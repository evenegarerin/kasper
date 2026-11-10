import type { ReactNode } from 'react';
import { Link as RouterLink } from 'react-router';
import Box from '@mui/material/Box';
import Paper from '@mui/material/Paper';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import FingerprintRoundedIcon from '@mui/icons-material/FingerprintRounded';
import LockOutlinedIcon from '@mui/icons-material/LockOutlined';
import NotificationsActiveRoundedIcon from '@mui/icons-material/NotificationsActiveRounded';
import { IconTile } from '../../components/IconTile';
import { EolBadge, SeverityBadge } from '../../components/SeverityBadge';
import { Wordmark } from '../../components/Wordmark';
import { ColorModeToggle } from '../../theme/ColorModeToggle';
import { fonts, radius, tokens, type ToneName } from '../../theme/theme';
import { useTranslation } from 'react-i18next';
import { LanguageSwitcher } from '../../i18n/LanguageSwitcher';

interface AuthLayoutProps {
  title: string;
  subtitle?: ReactNode;
  /** Optional status icon above the title (e.g. a mail icon on "Check your inbox"). */
  icon?: ReactNode;
  /** Tone of the status icon tile. Defaults to "unrated" (neutral). */
  iconTone?: ToneName;
  children: ReactNode;
}

const panelGrid = {
  backgroundImage:
    'linear-gradient(to right, rgb(231 234 240 / 0.045) 1px, transparent 1px), linear-gradient(to bottom, rgb(231 234 240 / 0.045) 1px, transparent 1px)',
  backgroundSize: '48px 48px',
  maskImage: 'radial-gradient(ellipse 80% 60% at 30% 55%, #000 25%, transparent 80%)',
};

/** Illustrative alert email; decorative, so hidden from assistive tech. */
function SampleAlert() {
  const { t } = useTranslation();
  const row = (purl: string, detail: string, badge: ReactNode) => (
    <Stack direction="row" sx={{ alignItems: 'center', justifyContent: 'space-between', gap: 2, py: 1.25, borderTop: 1, borderColor: 'divider' }}>
      <Box sx={{ minWidth: 0 }}>
        <Typography sx={{ fontFamily: fonts.mono, fontSize: 12.5, color: 'text.primary', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
          {purl}
        </Typography>
        <Typography sx={{ fontSize: 12.5, color: 'text.secondary' }}>{detail}</Typography>
      </Box>
      {badge}
    </Stack>
  );
  return (
    <Box
      aria-hidden="true"
      sx={{
        mt: 4,
        maxWidth: 420,
        bgcolor: 'background.raised',
        border: 1,
        borderColor: tokens.nightRuleStrong,
        borderRadius: `${radius.lg}px`,
        boxShadow: 4,
        px: 2.25,
        pt: 1.75,
        pb: 0.5,
      }}
    >
      <Stack direction="row" sx={{ alignItems: 'center', gap: 1.25, pb: 1.5 }}>
        <Box sx={{ width: 28, height: 28, display: 'grid', placeItems: 'center', borderRadius: '50%', bgcolor: 'lamp.main', color: tokens.ink }}>
          <NotificationsActiveRoundedIcon sx={{ fontSize: 16 }} />
        </Box>
        <Box sx={{ minWidth: 0 }}>
          <Typography sx={{ fontSize: 13.5, fontWeight: 650, lineHeight: 1.3 }}>{t('auth.layout.sampleTitle', { repo: 'acme/storefront-web' })}</Typography>
          <Typography sx={{ fontSize: 12, color: 'text.secondary' }}>{t('auth.layout.sampleWhen')}</Typography>
        </Box>
      </Stack>
      {row('pkg:npm/next@13.4.19', t('auth.layout.sampleEol', { name: 'next 13' }), <EolBadge />)}
      {row('pkg:npm/lodash@4.17.20', t('auth.layout.sampleAdvisory'), <SeverityBadge severity="HIGH" />)}
    </Box>
  );
}

/** Split layout: an ink brand panel with the promise, and the form in a card on the working side. */
export function AuthLayout({ title, subtitle, icon, iconTone = 'unrated', children }: AuthLayoutProps) {
  const { t } = useTranslation();
  return (
    <Box sx={{ minHeight: '100dvh', display: 'grid', gridTemplateColumns: { xs: 'minmax(0, 1fr)', md: 'minmax(360px, 5fr) 7fr' } }}>
      <Box
        data-mui-color-scheme="dark"
        sx={{
          position: 'relative',
          overflow: 'hidden',
          display: { xs: 'none', md: 'flex' },
          flexDirection: 'column',
          justifyContent: 'space-between',
          bgcolor: tokens.ink,
          color: 'text.primary',
          p: { md: 5, lg: 6 },
          borderRight: 1,
          borderColor: 'divider',
        }}
      >
        <Box aria-hidden="true" sx={{ position: 'absolute', inset: 0, pointerEvents: 'none', ...panelGrid }} />
        <Box
          aria-hidden="true"
          sx={{
            position: 'absolute',
            pointerEvents: 'none',
            width: 560,
            height: 560,
            left: -140,
            top: '38%',
            borderRadius: '50%',
            background: 'radial-gradient(closest-side, rgb(255 201 60 / 0.10), rgb(255 201 60 / 0.03) 60%, transparent)',
          }}
        />
        <Box component={RouterLink} to="/" sx={{ position: 'relative', color: 'inherit', textDecoration: 'none', alignSelf: 'flex-start' }} aria-label={t('auth.layout.home')}>
          <Wordmark />
        </Box>
        <Box sx={{ position: 'relative' }}>
          <Typography variant="eyebrow" component="p" sx={{ color: 'lamp.main', mb: 1.5 }}>
            {t('auth.layout.eyebrow')}
          </Typography>
          <Typography sx={{ fontSize: { md: 32, lg: 38 }, fontWeight: 740, letterSpacing: '-0.03em', lineHeight: 1.05, maxWidth: 420, textWrap: 'balance' }}>
            {t('auth.layout.promise')}
          </Typography>
          <SampleAlert />
        </Box>
        <Stack component="ul" spacing={1.25} sx={{ position: 'relative', listStyle: 'none', p: 0, m: 0 }}>
          <Stack component="li" direction="row" spacing={1.25} sx={{ alignItems: 'center' }}>
            <LockOutlinedIcon aria-hidden="true" sx={{ fontSize: 18, color: 'lamp.main' }} />
            <Typography variant="body2" sx={{ color: 'text.secondary' }}>
              {t('auth.layout.metadata')}
            </Typography>
          </Stack>
          <Stack component="li" direction="row" spacing={1.25} sx={{ alignItems: 'center' }}>
            <FingerprintRoundedIcon aria-hidden="true" sx={{ fontSize: 18, color: 'lamp.main' }} />
            <Typography variant="body2" sx={{ color: 'text.secondary' }}>
              {t('auth.layout.pinned')}
            </Typography>
          </Stack>
        </Stack>
      </Box>

      <Stack
        sx={(t) => ({
          position: 'relative',
          bgcolor: 'background.default',
          // A faint grid behind the card on the working side, too; quieter than the brand panel.
          '&::before': {
            content: '""',
            display: { xs: 'none', md: 'block' },
            position: 'absolute',
            inset: 0,
            pointerEvents: 'none',
            backgroundImage:
              'linear-gradient(to right, rgb(14 23 38 / 0.04) 1px, transparent 1px), linear-gradient(to bottom, rgb(14 23 38 / 0.04) 1px, transparent 1px)',
            backgroundSize: '48px 48px',
            maskImage: 'radial-gradient(ellipse 60% 55% at 50% 45%, #000 20%, transparent 75%)',
            ...t.applyStyles('dark', {
              backgroundImage:
                'linear-gradient(to right, rgb(231 234 240 / 0.035) 1px, transparent 1px), linear-gradient(to bottom, rgb(231 234 240 / 0.035) 1px, transparent 1px)',
            }),
          },
        })}
      >
        <Stack direction="row" sx={{ position: 'relative', justifyContent: 'space-between', alignItems: 'center', px: { xs: 2, sm: 4 }, py: 2 }}>
          <Box component={RouterLink} to="/" sx={{ color: 'text.primary', textDecoration: 'none', display: { md: 'none' } }} aria-label={t('auth.layout.home')}>
            <Wordmark size={20} />
          </Box>
          <Box sx={{ ml: 'auto', display: 'flex', alignItems: 'center', gap: 0.5 }}>
            <LanguageSwitcher />
            <ColorModeToggle />
          </Box>
        </Stack>
        <Box
          component="main"
          sx={{ position: 'relative', flexGrow: 1, display: 'flex', alignItems: 'center', justifyContent: 'center', px: 2, pt: { xs: 1, sm: 2 }, pb: { xs: 6, sm: 10 } }}
        >
          <Paper
            variant="outlined"
            sx={{
              width: '100%',
              maxWidth: 452,
              p: { xs: 3, sm: 5 },
              borderRadius: `${radius.xl}px`,
              boxShadow: 2,
              position: 'relative',
              overflow: 'hidden',
              // The lamp edge, as on the app header.
              '&::before': { content: '""', position: 'absolute', insetInline: 0, top: 0, height: 3, bgcolor: 'lamp.main' },
            }}
          >
            {icon ? (
              <IconTile size={48} iconSize={26} tone={iconTone} sx={{ display: 'grid', mb: 2.5 }}>
                {icon}
              </IconTile>
            ) : null}
            <Typography variant="h4" component="h1" sx={{ mb: subtitle ? 1 : 3, textWrap: 'balance' }}>
              {title}
            </Typography>
            {subtitle ? (
              <Typography color="text.secondary" sx={{ mb: 3.5, textWrap: 'pretty' }}>
                {subtitle}
              </Typography>
            ) : null}
            {children}
          </Paper>
        </Box>
      </Stack>
    </Box>
  );
}
