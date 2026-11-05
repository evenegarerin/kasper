import { Link as RouterLink } from 'react-router';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Container from '@mui/material/Container';
import Link from '@mui/material/Link';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { Wordmark } from '../../components/Wordmark';
import { ColorModeToggle } from '../../theme/ColorModeToggle';
import { fonts, tokens } from '../../theme/theme';
import { SetupSection } from './SetupSection';
import { WatchLog } from './WatchLog';

const HEADER_HEIGHT = 68;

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
            <Link href="#privacy" color="text.secondary">
              What’s sent
            </Link>
            <Link href="#watch" color="text.secondary">
              What’s watched
            </Link>
            <Link href="#setup" color="text.secondary">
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

function Hero() {
  return (
    <Box
      component="section"
      aria-labelledby="hero-title"
      sx={{
        minHeight: { md: `calc(100svh - ${HEADER_HEIGHT}px)` },
        display: 'flex',
        alignItems: 'center',
        py: { xs: 8, md: 6 },
      }}
    >
      <Container maxWidth="lg">
        <Box
          sx={{
            display: 'grid',
            gridTemplateColumns: { xs: '1fr', md: '7fr 6fr' },
            gap: { xs: 7, md: 8 },
            alignItems: 'center',
          }}
        >
          <Box sx={{ minWidth: 0 }}>
            <Typography
              id="hero-title"
              variant="h1"
              sx={{ fontSize: 'clamp(3rem, 7.2vw, 6.4rem)', mb: 3, textWrap: 'balance' }}
            >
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
                    backgroundImage: `linear-gradient(transparent 14%, ${tokens.lamp} 14%, ${tokens.lamp} 94%, transparent 94%)`,
                  },
                  px: 0.5,
                  mx: -0.5,
                  boxDecorationBreak: 'clone',
                }}
              >
                months.
              </Box>
            </Typography>
            <Typography sx={{ fontSize: { xs: 18, md: 20 }, lineHeight: 1.55, color: 'text.secondary', maxWidth: 540, mb: 4 }}>
              A git pre-push hook sends Kasper the packages, base images and runtimes your repository uses. When any of
              them turns vulnerable or reaches end-of-life, you get an email, even if you never push again.
            </Typography>
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2} sx={{ alignItems: { sm: 'center' }, mb: 4 }}>
              <Button component={RouterLink} to="/register" variant="contained" size="large" sx={{ px: 3.5, py: 1.4, fontSize: 17 }}>
                Create account
              </Button>
              <Button href="#setup" size="large" color="inherit" sx={{ fontSize: 17 }}>
                See the hook
              </Button>
            </Stack>
            <Typography sx={{ fontFamily: fonts.mono, fontSize: 13, color: 'text.secondary' }}>
              Sends dependency metadata. Never source code.
            </Typography>
          </Box>
          <WatchLog />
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
    { "purl": "pkg:docker/node@18-alpine", "direct": true }
  ],
  "edges": [ ["next", "postcss"] ]
}`;

function PrivacySection() {
  return (
    <Box
      component="section"
      id="privacy"
      aria-labelledby="privacy-title"
      sx={{ bgcolor: tokens.ink, color: tokens.nightText, py: { xs: 10, md: 14 }, scrollMarginTop: HEADER_HEIGHT }}
    >
      <Container maxWidth="lg">
        <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', md: '1fr 1fr' }, gap: { xs: 6, md: 10 }, alignItems: 'center' }}>
          <Box>
            <Typography id="privacy-title" variant="h2" sx={{ fontSize: 'clamp(2.2rem, 4.5vw, 3.4rem)', mb: 3 }}>
              Kasper reads your dependency list, not your code.
            </Typography>
            <Typography sx={{ fontSize: 18, lineHeight: 1.65, color: tokens.nightMuted, mb: 3, maxWidth: 520 }}>
              The scanner runs on your machine. It resolves what your project depends on and sends only that: package
              names and versions, base images, runtimes, and how they depend on each other. Your source code and file
              contents never leave the machine.
            </Typography>
            <Typography sx={{ fontSize: 18, lineHeight: 1.65, color: tokens.nightMuted, maxWidth: 520 }}>
              The hook script is pinned by its SHA-256 hash. If what we serve ever changes, your push stops instead of
              running something you didn’t approve.
            </Typography>
          </Box>
          <Box sx={{ minWidth: 0 }}>
            <Typography sx={{ fontFamily: fonts.mono, fontSize: 12.5, color: tokens.lamp, mb: 1.5 }}>
              Illustration of what a push sends (shortened)
            </Typography>
            <Box
              component="pre"
              tabIndex={0}
              aria-label="Example of the data a push sends"
              sx={{
                m: 0,
                p: 3,
                bgcolor: tokens.night,
                border: 1,
                borderColor: tokens.nightRule,
                borderRadius: 2,
                fontFamily: fonts.mono,
                fontSize: 13,
                lineHeight: 1.7,
                overflowX: 'auto',
                color: tokens.nightText,
                '&:focus-visible': { outline: `2px solid ${tokens.lamp}` },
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

const WATCHED: Array<{ kind: string; examples: string; note: string }> = [
  {
    kind: 'Packages',
    examples: 'npm · Maven · PyPI',
    note: 'Direct and transitive. The dependency you never chose is usually the one with the advisory.',
  },
  {
    kind: 'Base images',
    examples: 'FROM node:18-alpine',
    note: 'The image your container starts from, tracked like any other dependency.',
  },
  {
    kind: 'Runtimes',
    examples: 'Node.js · Java · Python',
    note: 'End-of-life dates matter as much as advisories: no more security fixes after them.',
  },
];

function WatchedSection() {
  return (
    <Box component="section" id="watch" aria-labelledby="watch-title" sx={{ py: { xs: 10, md: 14 }, scrollMarginTop: HEADER_HEIGHT }}>
      <Container maxWidth="lg">
        <Typography id="watch-title" variant="h2" sx={{ fontSize: 'clamp(2.2rem, 4.5vw, 3.4rem)', mb: 2, maxWidth: 760, textWrap: 'balance' }}>
          Everything your build stands on
        </Typography>
        <Typography color="text.secondary" sx={{ fontSize: 18, mb: 6, maxWidth: 620 }}>
          Kasper keeps each branch’s technology list and checks it against new advisories and end-of-life dates. You
          choose how often to hear about it: every push, only on findings, a daily digest, or not at all.
        </Typography>
        <Box component="dl" sx={{ m: 0 }}>
          {WATCHED.map((item) => (
            <Box
              key={item.kind}
              sx={{
                display: 'grid',
                gridTemplateColumns: { xs: '1fr', md: '4fr 3fr 5fr' },
                gap: { xs: 1, md: 4 },
                alignItems: 'baseline',
                py: 3.5,
                borderTop: 1,
                borderColor: 'divider',
                '&:last-of-type': { borderBottom: 1, borderColor: 'divider' },
              }}
            >
              <Typography component="dt" sx={{ fontSize: 'clamp(1.8rem, 3.4vw, 2.6rem)', fontWeight: 720, letterSpacing: '-0.025em', lineHeight: 1.1 }}>
                {item.kind}
              </Typography>
              <Typography component="dd" sx={{ m: 0, fontFamily: fonts.mono, fontSize: 14, color: 'text.secondary' }}>
                {item.examples}
              </Typography>
              <Typography component="dd" sx={{ m: 0, fontSize: 17, lineHeight: 1.6 }}>
                {item.note}
              </Typography>
            </Box>
          ))}
        </Box>
      </Container>
    </Box>
  );
}

function FinalCta() {
  return (
    <Box component="section" aria-labelledby="cta-title" sx={{ bgcolor: 'lamp.main', color: tokens.ink, py: { xs: 9, md: 12 } }}>
      <Container maxWidth="lg">
        <Stack direction={{ xs: 'column', md: 'row' }} spacing={4} sx={{ alignItems: { md: 'center' }, justifyContent: 'space-between' }}>
          <Typography id="cta-title" variant="h2" sx={{ fontSize: 'clamp(2rem, 4.2vw, 3.2rem)', maxWidth: 720 }}>
            Set it up today. Hear from Kasper when it matters.
          </Typography>
          <Button
            component={RouterLink}
            to="/register"
            variant="contained"
            size="large"
            sx={{ bgcolor: tokens.ink, color: '#fff', px: 4, py: 1.6, fontSize: 17, flexShrink: 0, '&:hover': { bgcolor: tokens.inkSoft } }}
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
          <Stack direction="row" spacing={3}>
            <Link component={RouterLink} to="/login" color="text.secondary">
              Log in
            </Link>
            <Link component={RouterLink} to="/register" color="text.secondary">
              Create account
            </Link>
            <Link href="#setup" color="text.secondary">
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
        <PrivacySection />
        <WatchedSection />
        <SetupSection />
        <FinalCta />
      </Box>
      <Footer />
    </Box>
  );
}
