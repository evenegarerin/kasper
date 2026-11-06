import type { ReactNode } from 'react';
import { Link as RouterLink } from 'react-router';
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
import { EcosystemBadge } from '../../components/EcosystemBadge';
import { IconTile } from '../../components/IconTile';
import { KindIcon } from '../../components/KindIcon';
import { EolBadge, OkBadge, SeverityBadge } from '../../components/SeverityBadge';
import { Wordmark } from '../../components/Wordmark';
import { ColorModeToggle } from '../../theme/ColorModeToggle';
import { fonts, radius, tokens } from '../../theme/theme';
import { SectionIntro } from './landingParts';
import { gridBackdrop, HEADER_HEIGHT, riseIn } from './landingStyles';
import { SetupSection } from './SetupSection';
import { WatchLog } from './WatchLog';

function Header() {
  return (
    <Box
      component="header"
      sx={{
        position: 'sticky',
        top: 0,
        zIndex: 10,
        height: HEADER_HEIGHT,
        bgcolor: 'background.default',
        borderBottom: 1,
        borderColor: 'divider',
      }}
    >
      <Container maxWidth="lg" sx={{ height: '100%' }}>
        <Stack direction="row" sx={{ height: '100%', alignItems: 'center', gap: { xs: 1, sm: 3 } }}>
          <Box component={RouterLink} to="/" aria-label="Kasper home" sx={{ color: 'text.primary', textDecoration: 'none', display: 'inline-flex' }}>
            <Wordmark />
          </Box>
          <Stack component="nav" aria-label="Page sections" direction="row" spacing={3} sx={{ display: { xs: 'none', md: 'flex' }, ml: 3 }}>
            <Link href="#how" color="text.secondary" underline="hover">
              How it works
            </Link>
            <Link href="#privacy" color="text.secondary" underline="hover">
              What’s sent
            </Link>
            <Link href="#watch" color="text.secondary" underline="hover">
              What’s watched
            </Link>
            <Link href="#setup" color="text.secondary" underline="hover">
              Setup
            </Link>
          </Stack>
          <Box sx={{ flexGrow: 1 }} />
          <ColorModeToggle />
          <Button component={RouterLink} to="/login" color="inherit" sx={{ display: { xs: 'none', sm: 'inline-flex' } }}>
            Log in
          </Button>
          <Button component={RouterLink} to="/register" variant="contained">
            Create account
          </Button>
        </Stack>
      </Container>
    </Box>
  );
}

const TRUST: Array<{ icon: ReactNode; label: string }> = [
  { icon: <LockOutlinedIcon />, label: 'Metadata only, never source code' },
  { icon: <FingerprintRoundedIcon />, label: 'Hook pinned by SHA-256' },
  { icon: <MarkEmailUnreadOutlinedIcon />, label: 'Alerts by email' },
];

function Hero() {
  return (
    <Box
      component="section"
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
      {/* The lamp: a soft warm glow behind the watch log. */}
      <Box
        aria-hidden="true"
        sx={{
          position: 'absolute',
          pointerEvents: 'none',
          width: { xs: 420, md: 720 },
          height: { xs: 420, md: 720 },
          right: { xs: -160, md: '2%' },
          top: { xs: '52%', md: '50%' },
          transform: 'translateY(-50%)',
          borderRadius: '50%',
          background: 'radial-gradient(closest-side, rgb(255 201 60 / 0.20), rgb(255 201 60 / 0.06) 55%, transparent)',
        }}
      />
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
                A pre-push hook that keeps watching
              </Typography>
            </Stack>
            <Typography id="hero-title" variant="display1" sx={{ mb: 3, textWrap: 'balance', ...riseIn(60) }}>
              Push once.
              <br />
              Get warned for{' '}
              <Box
                component="span"
                sx={{
                  backgroundImage: `linear-gradient(transparent 62%, ${tokens.lamp} 62%, ${tokens.lamp} 92%, transparent 92%)`,
                  color: 'text.primary',
                  [`[data-mui-color-scheme="dark"] &`]: {
                    color: tokens.ink,
                    backgroundImage: `linear-gradient(transparent 10%, ${tokens.lamp} 10%, ${tokens.lamp} 96%, transparent 96%)`,
                  },
                  px: 0.75,
                  mx: -0.25,
                  borderRadius: '4px',
                  boxDecorationBreak: 'clone',
                }}
              >
                ever.
              </Box>
            </Typography>
            <Typography
              sx={{ fontSize: { xs: 18, md: 20 }, lineHeight: 1.55, color: 'text.secondary', maxWidth: 540, mb: 4, textWrap: 'pretty', ...riseIn(120) }}
            >
              A git pre-push hook sends Kasper the dependencies of your npm, Go, Python and Maven projects. When any of
              them turns vulnerable or reaches end-of-life, you get an email, even if you never push again.
            </Typography>
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} sx={{ alignItems: { sm: 'center' }, mb: 4.5, ...riseIn(180) }}>
              <Button
                component={RouterLink}
                to="/register"
                variant="contained"
                size="large"
                endIcon={<ArrowForwardRoundedIcon />}
                sx={{ px: 3, minHeight: 50, fontSize: 17 }}
              >
                Create account
              </Button>
              <Button href="#setup" size="large" variant="outlined" color="inherit" sx={{ minHeight: 50, fontSize: 17, px: 3 }}>
                See the hook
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
                  key={item.label}
                  direction="row"
                  sx={{ alignItems: 'center', gap: 0.75, color: 'text.secondary', fontSize: 13.5, '& svg': { fontSize: 18, color: 'text.primary' } }}
                >
                  {item.icon}
                  {item.label}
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

const HOW: Array<{ icon: ReactNode; when: string; title: string; body: string; accent?: boolean }> = [
  {
    icon: <UploadRoundedIcon />,
    when: 'On git push',
    title: 'The hook runs',
    body: 'Git calls the pre-push hook. It downloads the Kasper script and runs it only if its SHA-256 matches the pinned hash.',
  },
  {
    icon: <AccountTreeOutlinedIcon />,
    when: 'On your machine',
    title: 'Your stack is mapped',
    body: 'The script reads the dependency files in the pushed commit and builds a graph of your packages. Code stays local.',
  },
  {
    icon: <Inventory2OutlinedIcon />,
    when: 'On file',
    title: 'Kasper keeps the list',
    body: 'Each branch’s technology list is stored and checked against new advisories and end-of-life dates.',
  },
  {
    icon: <NotificationsActiveRoundedIcon />,
    when: 'Months later',
    title: 'You hear about it',
    body: 'A new advisory or an end-of-life date lands in your inbox, even if nobody has pushed since.',
    accent: true,
  },
];

function HowSection() {
  return (
    <Box component="section" id="how" aria-labelledby="how-title" sx={{ py: { xs: 9, md: 13 }, scrollMarginTop: HEADER_HEIGHT }}>
      <Container maxWidth="lg">
        <SectionIntro
          id="how-title"
          eyebrow="How it works"
          title="One hook at push time. A lamp that stays lit."
          lead="You set it up once. After that, Kasper does the remembering."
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
              key={step.title}
              variant="outlined"
              sx={{
                position: 'relative',
                p: 3,
                display: 'grid',
                gridTemplateColumns: { xs: '44px 1fr', sm: '1fr' },
                columnGap: 2,
                rowGap: 1.5,
                alignContent: 'start',
                ...(step.accent ? { borderColor: 'lamp.main', boxShadow: '0 0 0 3px rgb(255 201 60 / 0.18)' } : null),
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
                  {step.when}
                </Typography>
                <Typography variant="h6" component="h3" sx={{ fontSize: 19, mt: 0.5, mb: 1 }}>
                  {step.title}
                </Typography>
                <Typography sx={{ color: 'text.secondary', fontSize: 15, lineHeight: 1.6 }}>{step.body}</Typography>
              </Box>
            </Paper>
          ))}
        </Box>
      </Container>
    </Box>
  );
}

const SENT_EXAMPLE = `{
  "remote": "git@github.com:acme/storefront-web.git",
  "branch": "main",
  "commit": "9be4410",
  "nodes": [
    { "purl": "pkg:npm/next@13.4.19", "direct": true },
    { "purl": "pkg:npm/postcss@8.4.14" },
    { "purl": "pkg:npm/react@18.2.0", "direct": true }
  ],
  "edges": [ ["next", "postcss"] ]
}`;

const PRIVACY_POINTS: Array<{ icon: ReactNode; title: string; body: string }> = [
  {
    icon: <ComputerOutlinedIcon />,
    title: 'The script runs on your machine',
    body: 'It reads the dependency files in the commit you push (package-lock.json, go.mod, requirements.txt, pom.xml) and sends only what they list: package names and versions, the Go version, and how packages depend on each other. Your source code never leaves the machine.',
  },
  {
    icon: <FingerprintRoundedIcon />,
    title: 'Pinned by its SHA-256 hash',
    body: 'If what we serve ever changes, your push stops instead of running something you didn’t approve.',
  },
];

function PrivacySection() {
  return (
    <Box
      component="section"
      id="privacy"
      data-mui-color-scheme="dark"
      aria-labelledby="privacy-title"
      sx={{ position: 'relative', overflow: 'hidden', bgcolor: tokens.ink, color: 'text.primary', py: { xs: 9, md: 13 }, scrollMarginTop: HEADER_HEIGHT }}
    >
      <Box aria-hidden="true" sx={(t) => ({ position: 'absolute', inset: 0, pointerEvents: 'none', ...gridBackdrop(t) })} />
      <Container maxWidth="lg" sx={{ position: 'relative' }}>
        <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', md: '1fr 1fr' }, gap: { xs: 6, md: 10 }, alignItems: 'center' }}>
          <Box sx={{ minWidth: 0 }}>
            <Typography variant="eyebrow" sx={{ color: 'lamp.main', display: 'block', mb: 1.5 }}>
              What’s sent
            </Typography>
            <Typography id="privacy-title" variant="display2" sx={{ mb: 4, textWrap: 'balance' }}>
              Kasper reads your dependency list, not your code.
            </Typography>
            <Stack component="ul" spacing={3} sx={{ listStyle: 'none', p: 0, m: 0 }}>
              {PRIVACY_POINTS.map((p) => (
                <Stack component="li" key={p.title} direction="row" spacing={2}>
                  <IconTile size={40} iconSize={20} sx={{ bgcolor: 'background.raised', color: 'lamp.main' }}>
                    {p.icon}
                  </IconTile>
                  <Box>
                    <Typography variant="h6" component="h3" sx={{ mb: 0.5 }}>
                      {p.title}
                    </Typography>
                    <Typography sx={{ fontSize: 16, lineHeight: 1.65, color: 'text.secondary', maxWidth: 500 }}>{p.body}</Typography>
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
                Illustration of what a push sends (shortened)
              </Typography>
              <Typography sx={{ fontFamily: fonts.mono, fontSize: 12, color: 'lamp.main', whiteSpace: 'nowrap' }}>JSON</Typography>
            </Stack>
            <Box
              component="pre"
              tabIndex={0}
              aria-label="Example of the data a push sends"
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

const WATCHED: Array<{ kind: string; label: string; ecosystems: string[]; examples?: string; note: string }> = [
  {
    kind: 'package',
    label: 'Packages',
    ecosystems: ['npm', 'go', 'pypi', 'maven'],
    note: 'The full tree from package-lock.json: the dependency you never chose is usually the one with the advisory. Plus the modules in go.mod, pinned packages in requirements.txt and direct dependencies in pom.xml.',
  },
  {
    kind: 'runtime',
    label: 'Go version',
    ecosystems: ['go'],
    examples: 'go 1.22 in go.mod',
    note: 'End-of-life dates matter as much as advisories: no more security fixes after them.',
  },
];

function WatchedSection() {
  return (
    <Box component="section" id="watch" aria-labelledby="watch-title" sx={{ py: { xs: 9, md: 13 }, scrollMarginTop: HEADER_HEIGHT }}>
      <Container maxWidth="lg">
        <SectionIntro
          id="watch-title"
          eyebrow="What’s watched"
          title="What your build stands on"
          lead="Kasper keeps each branch’s technology list and checks it against new advisories and end-of-life dates. Today the hook reads npm, Go, Python and Maven projects, with more project types to follow. You choose how often to hear about it: every push, only on findings, a daily digest, or not at all."
        />
        <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', md: `repeat(${WATCHED.length}, 1fr)` }, gap: { xs: 2, md: 2.5 } }}>
          {WATCHED.map((item) => (
            <Paper key={item.kind} component="article" variant="outlined" sx={{ p: 3, display: 'flex', flexDirection: 'column', gap: 2 }}>
              <Stack direction="row" spacing={2} sx={{ alignItems: 'center' }}>
                <IconTile size={44} iconSize={22} sx={{ color: 'text.primary' }}>
                  <KindIcon kind={item.kind} />
                </IconTile>
                <Typography variant="h5" component="h3">
                  {item.label}
                </Typography>
              </Stack>
              <Typography sx={{ fontSize: 15.5, lineHeight: 1.6, color: 'text.secondary', flexGrow: 1 }}>{item.note}</Typography>
              <Stack direction="row" sx={{ gap: 1.5, flexWrap: 'wrap', alignItems: 'center', pt: 2, borderTop: 1, borderColor: 'divider' }}>
                {item.ecosystems.map((e) => (
                  <EcosystemBadge key={e} ecosystem={e} />
                ))}
                {item.examples ? (
                  <Typography component="code" sx={{ fontFamily: fonts.mono, fontSize: 12.5, color: 'text.secondary' }}>
                    {item.examples}
                  </Typography>
                ) : null}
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
              Findings, labelled plainly
            </Typography>
            <Typography sx={{ fontSize: 14.5, color: 'text.secondary', mt: 0.5 }}>
              Advisories carry their severity. End of life has its own label, because it’s about time, not severity.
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

function FinalCta() {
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
              Set it up today. Hear from Kasper when it matters.
            </Typography>
            <Typography sx={{ mt: 2, fontSize: 17, color: tokens.inkSoft, maxWidth: 560 }}>
              Five minutes per repository. No CI changes, no app to install.
            </Typography>
          </Box>
          <Button
            component={RouterLink}
            to="/register"
            variant="contained"
            size="large"
            endIcon={<ArrowForwardRoundedIcon />}
            sx={{
              alignSelf: { xs: 'flex-start', md: 'center' },
              bgcolor: tokens.ink,
              color: '#fff',
              px: 3.5,
              minHeight: 52,
              fontSize: 17,
              boxShadow: '0 10px 24px -10px rgb(14 23 38 / 0.6)',
              '&:hover': { bgcolor: tokens.inkSoft },
              '&.Mui-focusVisible': { outlineColor: tokens.ink },
            }}
          >
            Create account
          </Button>
        </Stack>
      </Container>
    </Box>
  );
}

function Footer() {
  return (
    <Box component="footer" sx={{ py: 5, borderTop: 1, borderColor: 'divider' }}>
      <Container maxWidth="lg">
        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2} sx={{ justifyContent: 'space-between', alignItems: { sm: 'center' } }}>
          <Wordmark size={18} />
          <Stack direction="row" sx={{ columnGap: 3, rowGap: 1, flexWrap: 'wrap' }}>
            <Link component={RouterLink} to="/login" color="text.secondary" underline="hover">
              Log in
            </Link>
            <Link component={RouterLink} to="/register" color="text.secondary" underline="hover">
              Create account
            </Link>
            <Link href="#setup" color="text.secondary" underline="hover">
              Setup
            </Link>
          </Stack>
          <Typography variant="body2" color="text.secondary">
            © {new Date().getFullYear()} Progeek
          </Typography>
        </Stack>
      </Container>
    </Box>
  );
}

export function LandingPage() {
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
