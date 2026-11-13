import { useEffect, type ReactNode } from 'react';
import { Link as RouterLink, useLocation } from 'react-router';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Container from '@mui/material/Container';
import Link from '@mui/material/Link';
import Paper from '@mui/material/Paper';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import AccountTreeOutlinedIcon from '@mui/icons-material/AccountTreeOutlined';
import ArrowForwardRoundedIcon from '@mui/icons-material/ArrowForwardRounded';
import ComputerOutlinedIcon from '@mui/icons-material/ComputerOutlined';
import FingerprintRoundedIcon from '@mui/icons-material/FingerprintRounded';
import Inventory2OutlinedIcon from '@mui/icons-material/Inventory2Outlined';
import LockOutlinedIcon from '@mui/icons-material/LockOutlined';
import MarkEmailUnreadOutlinedIcon from '@mui/icons-material/MarkEmailUnreadOutlined';
import NotificationsActiveRoundedIcon from '@mui/icons-material/NotificationsActiveRounded';
import UploadRoundedIcon from '@mui/icons-material/UploadRounded';
import { useMe } from '../../api/queries';
import { EcosystemBadge } from '../../components/EcosystemBadge';
import { IconTile } from '../../components/IconTile';
import { KindIcon } from '../../components/KindIcon';
import { useScrollSpy } from '../../components/useScrollSpy';
import { EolBadge, OkBadge, SeverityBadge } from '../../components/SeverityBadge';
import { Wordmark } from '../../components/Wordmark';
import { LanguageSwitcher } from '../../i18n/LanguageSwitcher';
import { ColorModeToggle } from '../../theme/ColorModeToggle';
import { chromeHeaderSx, navLinkSx, WORDMARK_SIZE } from '../../theme/chrome';
import { fonts, radius, tokens } from '../../theme/theme';
import { AccountMenu } from '../app/AccountMenu';
import { SectionIntro } from './landingParts';
import { gridBackdrop, HEADER_HEIGHT, riseIn } from './landingStyles';
import { SetupSection } from './SetupSection';
import { WatchLog } from './WatchLog';
import { useTranslation } from 'react-i18next';

const NAV_SECTIONS: Array<{ id: string; key: 'how' | 'sent' | 'watched' | 'setup' }> = [
  { id: 'how', key: 'how' },
  { id: 'privacy', key: 'sent' },
  { id: 'watch', key: 'watched' },
  { id: 'setup', key: 'setup' },
];

const SPY_IDS = ['intro', ...NAV_SECTIONS.map((s) => s.id)];

function SessionActions() {
  const { t } = useTranslation();
  const me = useMe();
  if (me.data) {
    return <AccountMenu email={me.data.email} />;
  }
  return (
    <Stack direction="row" sx={{ alignItems: 'center', gap: { xs: 1, sm: 3 }, visibility: me.isPending ? 'hidden' : undefined }}>
      <Button component={RouterLink} to="/login" color="inherit" sx={{ display: { xs: 'none', sm: 'inline-flex' } }}>
        {t('landing.header.login')}
      </Button>
      <Button component={RouterLink} to="/register" variant="contained">
        {t('landing.header.register')}
      </Button>
    </Stack>
  );
}

function Header() {
  const { t } = useTranslation();
  const active = useScrollSpy(SPY_IDS, { offset: HEADER_HEIGHT });
  return (
    <Box component="header" sx={chromeHeaderSx}>
      <Container maxWidth="lg" sx={{ height: '100%' }}>
        <Stack direction="row" sx={{ height: '100%', alignItems: 'center', gap: { xs: 1, sm: 3 } }}>
          <Box component={RouterLink} to="/" aria-label={t('landing.header.home')} sx={{ color: 'text.primary', textDecoration: 'none', display: 'inline-flex' }}>
            <Wordmark size={WORDMARK_SIZE} />
          </Box>
          <Stack component="nav" aria-label={t('landing.header.sections')} direction="row" spacing={3} sx={{ display: { xs: 'none', md: 'flex' }, ml: 3 }}>
            {NAV_SECTIONS.map((section) => {
              const current = active === section.id;
              return (
                <Link
                  key={section.id}
                  href={`#${section.id}`}
                  aria-current={current ? 'location' : undefined}
                  sx={navLinkSx}
                >
                  {t(`landing.header.${section.key}`)}
                </Link>
              );
            })}
          </Stack>
          <Box sx={{ flexGrow: 1 }} />
          <Stack direction="row" sx={{ alignItems: 'center', gap: 0.5 }}>
            <LanguageSwitcher />
            <ColorModeToggle />
          </Stack>
          <SessionActions />
        </Stack>
      </Container>
    </Box>
  );
}

const TRUST: Array<{ icon: ReactNode; key: 'metadata' | 'pinned' | 'email' }> = [
  { icon: <LockOutlinedIcon />, key: 'metadata' },
  { icon: <FingerprintRoundedIcon />, key: 'pinned' },
  { icon: <MarkEmailUnreadOutlinedIcon />, key: 'email' },
];

const heroCtaSx = { px: 3, minHeight: 50, fontSize: 17 } as const;

function Hero() {
  const { t } = useTranslation();
  const email = useMe().data?.email;
  return (
    <Box
      component="section"
      id="intro"
      aria-labelledby="hero-title"
      sx={{
        position: 'relative',
        overflow: 'hidden',
        minHeight: { md: `calc(100svh - ${HEADER_HEIGHT}px)` },
        display: 'flex',
        alignItems: 'center',
        py: { xs: 7, md: 8 },
      }}
    >
      <Box aria-hidden="true" sx={(t) => ({ position: 'absolute', inset: 0, pointerEvents: 'none', ...gridBackdrop(t) })} />
      <Container maxWidth="lg" sx={{ position: 'relative' }}>
        <Box
          sx={{
            display: 'grid',
            gridTemplateColumns: { xs: '1fr', md: '7fr 6fr' },
            gap: { xs: 6, md: 8 },
            alignItems: 'center',
          }}
        >
          <Box sx={{ minWidth: 0 }}>
            <Stack
              direction="row"
              sx={{
                display: 'inline-flex',
                alignItems: 'center',
                gap: 1,
                mb: 3,
                px: 1.25,
                py: 0.5,
                borderRadius: 999,
                border: 1,
                borderColor: 'divider',
                bgcolor: 'background.paper',
                boxShadow: 1,
                ...riseIn(0),
              }}
            >
              <Box aria-hidden="true" sx={{ width: 7, height: 7, borderRadius: '50%', bgcolor: 'lamp.main', boxShadow: '0 0 0 3px rgb(255 201 60 / 0.25)' }} />
              <Typography variant="eyebrow" component="span" sx={{ color: 'text.secondary', letterSpacing: '0.06em' }}>
                {t('landing.hero.eyebrow')}
              </Typography>
            </Stack>
            <Typography id="hero-title" variant="display1" sx={{ mb: 3, textWrap: 'balance', ...riseIn(60) }}>
              {t('landing.hero.line1')}
              <br />
              {t('landing.hero.line2')}{' '}
              <Box
                component="span"
                sx={{
                  backgroundImage: `linear-gradient(transparent 62%, ${tokens.lamp} 62%, ${tokens.lamp} 92%, transparent 92%)`,
                  color: 'text.primary',
                  [`[data-mui-color-scheme="dark"] &`]: {
                    color: 'lamp.main',
                    backgroundImage: 'linear-gradient(transparent 66%, rgb(255 201 60 / 0.24) 66%, rgb(255 201 60 / 0.24) 92%, transparent 92%)',
                  },
                  px: 0.75,
                  mx: -0.25,
                  borderRadius: '4px',
                  boxDecorationBreak: 'clone',
                }}
              >
                {t('landing.hero.highlight')}
              </Box>
            </Typography>
            <Typography
              sx={{ fontSize: { xs: 18, md: 20 }, lineHeight: 1.55, color: 'text.secondary', maxWidth: 540, mb: 4, textWrap: 'pretty', ...riseIn(120) }}
            >
              {t('landing.hero.lead')}
            </Typography>
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} sx={{ alignItems: { sm: 'center' }, mb: 4.5, ...riseIn(180) }}>
              {email ? (
                <AccountMenu
                  email={email}
                  trigger={(props) => (
                    <Button {...props} variant="contained" size="large" endIcon={<ArrowForwardRoundedIcon />} sx={heroCtaSx}>
                      {t('landing.header.openApp')}
                    </Button>
                  )}
                />
              ) : (
                <Button component={RouterLink} to="/register" variant="contained" size="large" endIcon={<ArrowForwardRoundedIcon />} sx={heroCtaSx}>
                  {t('landing.hero.cta')}
                </Button>
              )}
              <Button href="#setup" size="large" variant="outlined" color="inherit" sx={{ minHeight: 50, fontSize: 17, px: 3 }}>
                {t('landing.hero.seeHook')}
              </Button>
            </Stack>
            <Stack
              component="ul"
              direction={{ xs: 'column', sm: 'row' }}
              sx={{ listStyle: 'none', p: 0, m: 0, columnGap: { sm: 2.25 }, rowGap: 1.25, flexWrap: 'wrap', ...riseIn(240) }}
            >
              {TRUST.map((item) => (
                <Stack
                  component="li"
                  key={item.key}
                  direction="row"
                  sx={{ alignItems: 'center', gap: 0.75, color: 'text.secondary', fontSize: 13.5, '& svg': { fontSize: 18, color: 'text.primary' } }}
                >
                  {item.icon}
                  {t(`landing.trust.${item.key}`)}
                </Stack>
              ))}
            </Stack>
          </Box>
          <Box sx={{ minWidth: 0, ...riseIn(200) }}>
            <WatchLog />
          </Box>
        </Box>
      </Container>
    </Box>
  );
}

const HOW: Array<{ icon: ReactNode; key: 'push' | 'map' | 'file' | 'later'; accent?: boolean }> = [
  { icon: <UploadRoundedIcon />, key: 'push' },
  { icon: <AccountTreeOutlinedIcon />, key: 'map' },
  { icon: <Inventory2OutlinedIcon />, key: 'file' },
  { icon: <NotificationsActiveRoundedIcon />, key: 'later', accent: true },
];

function HowSection() {
  const { t } = useTranslation();
  return (
    <Box component="section" id="how" aria-labelledby="how-title" sx={{ py: { xs: 9, md: 13 }, scrollMarginTop: HEADER_HEIGHT }}>
      <Container maxWidth="lg">
        <SectionIntro
          id="how-title"
          eyebrow={t('landing.how.eyebrow')}
          title={t('landing.how.title')}
          lead={t('landing.how.lead')}
        />
        <Box
          component="ol"
          sx={{
            listStyle: 'none',
            p: 0,
            m: 0,
            display: 'grid',
            gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, 1fr)', md: 'repeat(4, 1fr)' },
            gap: { xs: 2, md: 2.5 },
          }}
        >
          {HOW.map((step, i) => (
            <Paper
              component="li"
              key={step.key}
              variant="outlined"
              sx={{
                position: 'relative',
                p: 3,
                display: 'grid',
                gridTemplateColumns: { xs: '44px 1fr', sm: '1fr' },
                columnGap: 2,
                rowGap: 1.5,
                alignContent: 'start',
                ...(step.accent ? { borderColor: 'lamp.dark', boxShadow: '0 0 0 3px rgb(255 201 60 / 0.18)' } : null),
              }}
            >
              <Stack direction="row" sx={{ alignItems: 'center', justifyContent: 'space-between', mb: { sm: 1 }, alignSelf: 'start' }}>
                <IconTile size={44} iconSize={22} accent={step.accent} sx={step.accent ? undefined : { color: 'text.primary' }}>
                  {step.icon}
                </IconTile>
                {i < HOW.length - 1 ? (
                  <ArrowForwardRoundedIcon aria-hidden="true" sx={{ color: 'text.disabled', display: { xs: 'none', md: 'block' } }} />
                ) : null}
              </Stack>
              <Box sx={{ minWidth: 0 }}>
                <Typography variant="eyebrow" sx={{ color: 'text.secondary' }}>
                  {t(`landing.how.steps.${step.key}.when`)}
                </Typography>
                <Typography variant="h6" component="h3" sx={{ fontSize: 19, mt: 0.5, mb: 1 }}>
                  {t(`landing.how.steps.${step.key}.title`)}
                </Typography>
                <Typography sx={{ color: 'text.secondary', fontSize: 15, lineHeight: 1.6 }}>{t(`landing.how.steps.${step.key}.body`)}</Typography>
              </Box>
            </Paper>
          ))}
        </Box>
      </Container>
    </Box>
  );
}

const SENT_EXAMPLE = `POST /api/v1/scans
Authorization: Bearer <token>
Content-Type: application/vnd.cyclonedx+json

{
  "bomFormat": "CycloneDX",
  "specVersion": "1.6",
  "version": 1,
  "metadata": {
    "tools": { "components": [{ "type": "application",
      "name": "kasper-hook", "version": "v1" }] },
    "authors": [{ "email": "dev@example.com" }],
    "component": {
      "type": "application", "bom-ref": "kasper:repository",
      "name": "shop-api",
      "externalReferences": [{ "type": "vcs",
        "url": "git@github.com:example/shop-api.git" }]
    },
    "properties": [
      { "name": "kasper:git:branch", "value": "main" },
      { "name": "kasper:git:commit", "value": "562167f1c982…" },
      { "name": "kasper:scanner:os", "value": "linux" }, …
    ]
  },
  "components": [
    { "bom-ref": "pkg:npm/next@13.4.19", "type": "library",
      "name": "next", "version": "13.4.19",
      "purl": "pkg:npm/next@13.4.19",
      "evidence": { "occurrences": [
        { "location": "package-lock.json" } ] } },
    { "bom-ref": "pkg:npm/postcss@8.4.14", … },
    { "bom-ref": "runtime:nodejs@18", "type": "platform",
      "name": "nodejs", "version": "18", … }
  ],
  "dependencies": [
    { "ref": "kasper:repository",
      "dependsOn": ["pkg:npm/next@13.4.19"] },
    { "ref": "pkg:npm/next@13.4.19",
      "dependsOn": ["pkg:npm/postcss@8.4.14"] }
  ]
}`;

const PRIVACY_POINTS: Array<{ icon: ReactNode; key: 'local' | 'pinned' }> = [
  { icon: <ComputerOutlinedIcon />, key: 'local' },
  { icon: <FingerprintRoundedIcon />, key: 'pinned' },
];

const DEPENDENCY_FILES = 'package-lock.json, poetry.lock, pom.xml, go.mod, Cargo.lock, …';

function PrivacySection() {
  const { t } = useTranslation();
  return (
    <Box
      component="section"
      id="privacy"
      data-mui-color-scheme="dark"
      aria-labelledby="privacy-title"
      sx={(theme) => ({
        position: 'relative',
        overflow: 'hidden',
        bgcolor: tokens.ink,
        color: 'text.primary',
        py: { xs: 9, md: 13 },
        scrollMarginTop: HEADER_HEIGHT,
        ...theme.applyStyles('dark', {
          bgcolor: tokens.nightSurface,
          borderBlock: `1px solid ${tokens.nightRuleStrong}`,
        }),
      })}
    >
      <Box aria-hidden="true" sx={(t) => ({ position: 'absolute', inset: 0, pointerEvents: 'none', ...gridBackdrop(t) })} />
      <Container maxWidth="lg" sx={{ position: 'relative' }}>
        <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', md: '1fr 1fr' }, gap: { xs: 6, md: 10 }, alignItems: 'center' }}>
          <Box sx={{ minWidth: 0 }}>
            <Typography variant="eyebrow" sx={{ color: 'lamp.main', display: 'block', mb: 1.5 }}>
              {t('landing.privacy.eyebrow')}
            </Typography>
            <Typography id="privacy-title" variant="display2" sx={{ mb: 4, textWrap: 'balance' }}>
              {t('landing.privacy.title')}
            </Typography>
            <Stack component="ul" spacing={3} sx={{ listStyle: 'none', p: 0, m: 0 }}>
              {PRIVACY_POINTS.map((p) => (
                <Stack component="li" key={p.key} direction="row" spacing={2}>
                  <IconTile size={40} iconSize={20} sx={{ bgcolor: 'background.raised', color: 'lamp.main' }}>
                    {p.icon}
                  </IconTile>
                  <Box>
                    <Typography variant="h6" component="h3" sx={{ mb: 0.5 }}>
                      {t(`landing.privacy.${p.key}.title`)}
                    </Typography>
                    <Typography sx={{ fontSize: 16, lineHeight: 1.65, color: 'text.secondary', maxWidth: 500 }}>
                      {t(`landing.privacy.${p.key}.body`, { files: DEPENDENCY_FILES })}
                    </Typography>
                  </Box>
                </Stack>
              ))}
            </Stack>
          </Box>
          <Box
            component="figure"
            sx={{
              m: 0,
              minWidth: 0,
              bgcolor: tokens.night,
              border: 1,
              borderColor: tokens.nightRuleStrong,
              borderRadius: `${radius.lg}px`,
              overflow: 'hidden',
              boxShadow: 4,
            }}
          >
            <Stack
              direction="row"
              sx={{ alignItems: 'center', justifyContent: 'space-between', gap: 2, px: 2, minHeight: 40, borderBottom: 1, borderColor: 'divider' }}
            >
              <Typography component="figcaption" sx={{ fontFamily: fonts.mono, fontSize: 12.5, color: 'text.secondary' }}>
                {t('landing.privacy.caption')}
              </Typography>
              <Typography sx={{ fontFamily: fonts.mono, fontSize: 12, color: 'lamp.main', whiteSpace: 'nowrap' }}>CycloneDX 1.6</Typography>
            </Stack>
            <Box
              component="pre"
              tabIndex={0}
              aria-label={t('landing.privacy.exampleLabel')}
              sx={{
                m: 0,
                p: { xs: 2, sm: 3 },
                fontFamily: fonts.mono,
                fontSize: 13,
                lineHeight: 1.7,
                overflowX: 'auto',
                color: 'text.primary',
                '&:focus-visible': { outline: `2px solid ${tokens.lamp}`, outlineOffset: -2 },
              }}
            >
              {SENT_EXAMPLE}
            </Box>
          </Box>
        </Box>
      </Container>
    </Box>
  );
}

const WATCHED: Array<{
  kind: 'library' | 'platform' | 'container';
  key: 'packages' | 'runtime' | 'images';
  ecosystems: string[];
}> = [
  {
    kind: 'library',
    key: 'packages',
    ecosystems: ['npm', 'pypi', 'maven', 'gradle', 'go', 'crates', 'composer', 'rubygems', 'nuget', 'swift', 'pub'],
  },
  { kind: 'platform', key: 'runtime', ecosystems: ['nodejs', 'python', 'java', 'go', 'dotnet'] },
  { kind: 'container', key: 'images', ecosystems: ['docker', 'github'] },
];

const WATCHED_FILES = { npmLock: 'package-lock.json', cargoLock: 'Cargo.lock' };

function WatchedSection() {
  const { t } = useTranslation();
  return (
    <Box component="section" id="watch" aria-labelledby="watch-title" sx={{ py: { xs: 9, md: 13 }, scrollMarginTop: HEADER_HEIGHT }}>
      <Container maxWidth="lg">
        <SectionIntro
          id="watch-title"
          eyebrow={t('landing.watched.eyebrow')}
          title={t('landing.watched.title')}
          lead={t('landing.watched.lead')}
        />
        <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', md: `repeat(${WATCHED.length}, 1fr)` }, gap: { xs: 2, md: 2.5 } }}>
          {WATCHED.map((item) => (
            <Paper
              key={item.kind}
              component="article"
              variant="outlined"
              sx={{ p: 3, display: 'grid', gridRow: 'span 3', gridTemplateRows: 'subgrid', rowGap: 2, alignContent: 'start' }}
            >
              <Stack direction="row" spacing={2} sx={{ alignItems: 'center' }}>
                <IconTile size={44} iconSize={22} sx={{ color: 'text.primary' }}>
                  <KindIcon kind={item.kind} />
                </IconTile>
                <Typography variant="h5" component="h3">
                  {t(`landing.watched.${item.key}.label`)}
                </Typography>
              </Stack>
              <Typography sx={{ fontSize: 15.5, lineHeight: 1.6, color: 'text.secondary' }}>
                {t(`landing.watched.${item.key}.note`, WATCHED_FILES)}
              </Typography>
              <Stack direction="row" sx={{ gap: 1.5, flexWrap: 'wrap', alignItems: 'center', alignContent: 'start', pt: 2, borderTop: 1, borderColor: 'divider' }}>
                {item.ecosystems.map((e) => (
                  <EcosystemBadge key={e} ecosystem={e} />
                ))}
              </Stack>
            </Paper>
          ))}
        </Box>
        <Paper
          variant="outlined"
          sx={{
            mt: { xs: 2, md: 2.5 },
            p: { xs: 2.5, md: 3 },
            bgcolor: 'background.subtle',
            boxShadow: 'none',
            display: 'flex',
            flexDirection: { xs: 'column', md: 'row' },
            alignItems: { md: 'center' },
            gap: { xs: 2, md: 4 },
          }}
        >
          <Box sx={{ flexShrink: 0, maxWidth: { md: 300 } }}>
            <Typography variant="h6" component="h3">
              {t('landing.watched.findingsTitle')}
            </Typography>
            <Typography sx={{ fontSize: 14.5, color: 'text.secondary', mt: 0.5 }}>
              {t('landing.watched.findingsBody')}
            </Typography>
          </Box>
          <Stack direction="row" sx={{ gap: 1, flexWrap: 'wrap' }}>
            <SeverityBadge severity="CRITICAL" size="md" />
            <SeverityBadge severity="HIGH" size="md" />
            <SeverityBadge severity="MODERATE" size="md" />
            <SeverityBadge severity="LOW" size="md" />
            <EolBadge size="md" />
            <OkBadge size="md" />
          </Stack>
        </Paper>
      </Container>
    </Box>
  );
}

const finalCtaSx = {
  alignSelf: { xs: 'flex-start', md: 'center' },
  bgcolor: tokens.ink,
  color: '#fff',
  px: 3.5,
  minHeight: 52,
  fontSize: 17,
  boxShadow: '0 10px 24px -10px rgb(14 23 38 / 0.6)',
  '&:hover': { bgcolor: tokens.inkSoft },
  '&.Mui-focusVisible': { outlineColor: tokens.ink },
} as const;

function FinalCta() {
  const { t } = useTranslation();
  const email = useMe().data?.email;
  return (
    <Box component="section" aria-labelledby="cta-title" sx={{ position: 'relative', overflow: 'hidden', bgcolor: 'lamp.main', color: tokens.ink, py: { xs: 8, md: 11 } }}>
      <Box
        aria-hidden="true"
        sx={{
          position: 'absolute',
          inset: 0,
          pointerEvents: 'none',
          backgroundImage:
            'linear-gradient(to right, rgb(14 23 38 / 0.07) 1px, transparent 1px), linear-gradient(to bottom, rgb(14 23 38 / 0.07) 1px, transparent 1px)',
          backgroundSize: '48px 48px',
          maskImage: 'linear-gradient(to left, #000, transparent 70%)',
        }}
      />
      <Container maxWidth="lg" sx={{ position: 'relative' }}>
        <Stack direction={{ xs: 'column', md: 'row' }} spacing={4} sx={{ alignItems: { md: 'center' }, justifyContent: 'space-between' }}>
          <Box>
            <Typography id="cta-title" variant="display2" sx={{ maxWidth: 720, textWrap: 'balance' }}>
              {t('landing.cta.title')}
            </Typography>
            <Typography sx={{ mt: 2, fontSize: 17, color: tokens.inkSoft, maxWidth: 560 }}>
              {t('landing.cta.lead')}
            </Typography>
          </Box>
          {email ? (
            <AccountMenu
              email={email}
              trigger={(props) => (
                <Button {...props} variant="contained" size="large" endIcon={<ArrowForwardRoundedIcon />} sx={finalCtaSx}>
                  {t('landing.header.openApp')}
                </Button>
              )}
            />
          ) : (
            <Button component={RouterLink} to="/register" variant="contained" size="large" endIcon={<ArrowForwardRoundedIcon />} sx={finalCtaSx}>
              {t('landing.cta.button')}
            </Button>
          )}
        </Stack>
      </Container>
    </Box>
  );
}

function Footer() {
  const { t } = useTranslation();
  const email = useMe().data?.email;
  return (
    <Box component="footer" sx={{ py: 5, borderTop: 1, borderColor: 'divider' }}>
      <Container maxWidth="lg">
        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2} sx={{ justifyContent: 'space-between', alignItems: { sm: 'center' } }}>
          <Wordmark size={18} />
          <Stack direction="row" sx={{ columnGap: 3, rowGap: 1, flexWrap: 'wrap' }}>
            {email ? (
              <AccountMenu
                email={email}
                trigger={(props) => (
                  <Link {...props} component="button" color="text.secondary" underline="hover" sx={{ font: 'inherit', verticalAlign: 'baseline' }}>
                    {t('landing.header.openApp')}
                  </Link>
                )}
              />
            ) : (
              <>
                <Link component={RouterLink} to="/login" color="text.secondary" underline="hover">
                  {t('landing.footer.login')}
                </Link>
                <Link component={RouterLink} to="/register" color="text.secondary" underline="hover">
                  {t('landing.footer.register')}
                </Link>
              </>
            )}
            <Link href="#setup" color="text.secondary" underline="hover">
              {t('landing.footer.setup')}
            </Link>
          </Stack>
          <Typography variant="body2" color="text.secondary">
            {t('landing.footer.copyright', { year: new Date().getFullYear() })}
          </Typography>
        </Stack>
      </Container>
    </Box>
  );
}

function decodeHashId(hash: string) {
  const raw = hash.slice(1);
  try {
    return decodeURIComponent(raw);
  } catch {
    return raw;
  }
}

function scrollToId(id: string) {
  const target = document.getElementById(id);
  if (target && typeof target.scrollIntoView === 'function') target.scrollIntoView();
}

function useScrollToHash() {
  const { hash, key } = useLocation();
  useEffect(() => {
    if (!hash) return;
    const id = decodeHashId(hash);
    scrollToId(id);
    const fonts = typeof document !== 'undefined' ? document.fonts : undefined;
    if (!fonts?.ready || fonts.status === 'loaded') return;
    let cancelled = false;
    let userScrolled = false;
    const markUserScrolled = () => {
      userScrolled = true;
    };
    const userScrollEvents = ['wheel', 'touchmove', 'keydown', 'pointerdown'] as const;
    userScrollEvents.forEach((type) => window.addEventListener(type, markUserScrolled, { passive: true }));
    fonts.ready.then(() => {
      if (!cancelled && !userScrolled) scrollToId(id);
    }).catch(() => undefined);
    return () => {
      cancelled = true;
      userScrollEvents.forEach((type) => window.removeEventListener(type, markUserScrolled));
    };
  }, [hash, key]);
}

export function LandingPage() {
  useScrollToHash();
  return (
    <Box sx={{ bgcolor: 'background.default', color: 'text.primary' }}>
      <Header />
      <Box component="main">
        <Hero />
        <HowSection />
        <PrivacySection />
        <WatchedSection />
        <SetupSection />
        <FinalCta />
      </Box>
      <Footer />
    </Box>
  );
}
