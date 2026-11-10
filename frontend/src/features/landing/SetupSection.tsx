import type { ReactNode } from 'react';
import { Link as RouterLink } from 'react-router';
import Alert from '@mui/material/Alert';
import AlertTitle from '@mui/material/AlertTitle';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Container from '@mui/material/Container';
import Link from '@mui/material/Link';
import Paper from '@mui/material/Paper';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import FingerprintRoundedIcon from '@mui/icons-material/FingerprintRounded';
import ShieldOutlinedIcon from '@mui/icons-material/ShieldOutlined';
import { CodeBlock, CodeLineMarker } from '../../components/CodeBlock';
import { hookSnippet } from '../../config';
import { isApiError } from '../../api/client';
import { useHookInfo } from '../../api/queries';
import { fonts, radius, tokens } from '../../theme/theme';
import { HEADER_HEIGHT } from './landingStyles';
import { visuallyHidden } from '../../components/a11y';

function Cmd({ children }: { children: ReactNode }) {
  return (
    <Box
      component="code"
      sx={{
        fontFamily: fonts.mono,
        fontSize: '0.88em',
        px: 0.75,
        py: 0.25,
        borderRadius: 1,
        bgcolor: 'background.subtle',
        border: 1,
        borderColor: 'divider',
        overflowWrap: 'anywhere',
        boxDecorationBreak: 'clone',
      }}
    >
      {children}
    </Box>
  );
}

const STEPS: Array<{ title: string; body: ReactNode }> = [
  {
    title: 'Create an account',
    body: (
      <>
        <Link component={RouterLink} to="/register">
          Register
        </Link>{' '}
        and open the verification link we email you.
      </>
    ),
  },
  {
    title: 'Create a token',
    body: (
      <>
        In <strong>Settings → API tokens</strong>, create one per machine. It’s shown once, so copy it right away.
      </>
    ),
  },
  {
    title: 'Give git the token',
    body: (
      <>
        Run <Cmd>git config --global kasper.token &lt;token&gt;</Cmd>
      </>
    ),
  },
  {
    title: 'Check your commit email',
    body: (
      <>
        <Cmd>git config user.email</Cmd> must be a verified address in your account. Add more addresses in Settings.
      </>
    ),
  },
  {
    title: 'Install the hook',
    body: (
      <>
        Paste the snippet into <Cmd>.git/hooks/pre-push</Cmd> (start a new file with <Cmd>#!/usr/bin/env bash</Cmd>, then run{' '}
        <Cmd>chmod +x .git/hooks/pre-push</Cmd>)
      </>
    ),
  },
];

/** A footnote under the hash block, referenced by a superscript marker in the snippet. */
function SnippetNote({ n, children }: { n: number; children: ReactNode }) {
  return (
    <Box component="li" id={`fn-hook-${n}`} sx={{ display: 'flex', gap: 1, alignItems: 'baseline', scrollMarginTop: HEADER_HEIGHT + 24 }}>
      <Box
        component="sup"
        sx={(t) => ({
          flexShrink: 0,
          minWidth: '1ch',
          fontFamily: fonts.mono,
          fontSize: 10.5,
          fontWeight: 700,
          lineHeight: 1,
          position: 'relative',
          top: '-0.45em',
          color: 'text.primary',
          ...t.applyStyles('dark', { color: tokens.lamp }),
        })}
      >
        {n}
      </Box>
      <Typography color="text.secondary" sx={{ fontSize: 13.5, lineHeight: 1.5, minWidth: 0 }}>
        {children}
      </Typography>
    </Box>
  );
}

/** Footnote markers after the snippet's `url=` and `expected_hash=` lines, linking to the notes. */
function snippetMarkers(code: string): Record<number, ReactNode> {
  const lines = code.split('\n');
  const markers: Record<number, ReactNode> = {};
  (['url=', 'expected_hash='] as const).forEach((prefix, i) => {
    const index = lines.findIndex((line) => line.trimStart().startsWith(prefix));
    if (index >= 0) {
      const n = i + 1;
      markers[index] = <CodeLineMarker label={String(n)} href={`#fn-hook-${n}`} ariaLabel={`Footnote ${n}`} />;
    }
  });
  return markers;
}

/** Line count of {@link hookSnippet}, so the loading placeholder has the same height. */
const SNIPPET_LINES = 27;

/**
 * The pre-push snippet with the released hook's URL and hash from `GET /api/hook`. Without a valid
 * release there is no snippet at all: copying one with a wrong hash would block every push.
 */
function HookSnippet() {
  const hook = useHookInfo();

  if (hook.isError) {
    const unavailable = isApiError(hook.error, 503);
    return (
      <Alert
        severity="warning"
        variant="outlined"
        action={
          unavailable ? undefined : (
            <Button color="inherit" size="small" onClick={() => void hook.refetch()} disabled={hook.isFetching}>
              Try again
            </Button>
          )
        }
      >
        <AlertTitle>{unavailable ? 'The hook snippet isn’t available right now' : 'Couldn’t load the hook snippet'}</AlertTitle>
        {import.meta.env.DEV && unavailable ? (
          <>
            This dev environment has no released hook yet. Run <Cmd>just hook-release</Cmd>, then reload the page.
          </>
        ) : unavailable ? (
          'The hook release isn’t available right now. Please check back later.'
        ) : (
          'Check your connection and try again.'
        )}
      </Alert>
    );
  }

  const info = hook.data;
  const code = info ? hookSnippet(info.url, info.sha256) : '';
  return (
    <>
      <Box sx={{ borderRadius: `${radius.lg}px`, boxShadow: 3 }}>
        <CodeBlock
          code={code}
          language="bash"
          lineMarkers={snippetMarkers(code)}
          loading={!info}
          loadingLines={SNIPPET_LINES}
          title=".git/hooks/pre-push"
          copyLabel="Copy hook snippet"
        />
      </Box>
      <Stack spacing={1.5}>
        <Stack
          direction="row"
          spacing={1.5}
          sx={{ alignItems: 'center', px: 2, py: 1.25, border: 1, borderColor: 'divider', borderRadius: `${radius.lg}px`, bgcolor: 'background.subtle' }}
        >
          <FingerprintRoundedIcon aria-hidden="true" sx={{ color: 'text.secondary', fontSize: 20 }} />
          <Box sx={{ minWidth: 0, flex: 1 }}>
            <Typography variant="eyebrow" component="p" sx={{ color: 'text.secondary', fontSize: 11 }}>
              Pinned SHA-256
            </Typography>
            {info ? (
              <Typography sx={{ fontFamily: fonts.mono, fontSize: 12.5, overflowWrap: 'anywhere' }}>{info.sha256}</Typography>
            ) : (
              <Typography sx={{ fontSize: 12.5 }}>
                <Skeleton variant="text" width="90%" aria-hidden="true" />
                <Box component="span" sx={visuallyHidden}>
                  Loading…
                </Box>
              </Typography>
            )}
          </Box>
        </Stack>
        {/* Inset so the footnote numbers line up under the fingerprint icon in the hash block. */}
        <Box component="ol" aria-label="Footnotes" sx={{ listStyle: 'none', m: 0, p: 0, pl: '22px', pr: 2, display: 'grid', gap: 0.75 }}>
          <SnippetNote n={1}>
            Check out exactly what the script does{' '}
            {info ? (
              <Link href={info.url} target="_blank" rel="noopener noreferrer">
                here
                <Box component="span" sx={visuallyHidden}>
                  {' '}
                  (the hook script, opens in a new tab)
                </Box>
              </Link>
            ) : (
              'here'
            )}
            .
          </SnippetNote>
          <SnippetNote n={2}>Pinned against a hash, so nobody can change what runs on your computer.</SnippetNote>
        </Box>
      </Stack>
    </>
  );
}

export function SetupSection() {
  return (
    <Box
      component="section"
      id="setup"
      aria-labelledby="setup-title"
      sx={{ py: { xs: 9, md: 13 }, scrollMarginTop: HEADER_HEIGHT, bgcolor: 'background.paper', borderTop: 1, borderBottom: 1, borderColor: 'divider' }}
    >
      <Container maxWidth="lg">
        <Box
          sx={{
            display: 'grid',
            gridTemplateColumns: { xs: '1fr', md: '5fr 7fr' },
            gap: { xs: 6, md: 8 },
            alignItems: 'start',
          }}
        >
          <Box sx={{ minWidth: 0 }}>
            <Typography variant="eyebrow" sx={{ color: 'text.secondary', display: 'block', mb: 1.5 }}>
              Setup
            </Typography>
            <Typography id="setup-title" variant="display2" sx={{ mb: 2.5, textWrap: 'balance' }}>
              Five minutes, once per repository
            </Typography>
            <Typography color="text.secondary" sx={{ fontSize: { xs: 17, md: 18 }, mb: 5, maxWidth: 460 }}>
              No CI changes, no app to install. Git runs the hook before every push. It needs only bash, git, curl
              and standard Unix tools, so it works on Linux, macOS and Git Bash on Windows.
            </Typography>
            <Box component="ol" sx={{ listStyle: 'none', p: 0, m: 0 }}>
              {STEPS.map((step, i) => {
                const last = i === STEPS.length - 1;
                return (
                  <Box
                    component="li"
                    key={step.title}
                    sx={{ display: 'grid', gridTemplateColumns: '36px 1fr', columnGap: 2, position: 'relative' }}
                  >
                    {last ? null : (
                      <Box
                        aria-hidden="true"
                        sx={{ position: 'absolute', left: 17.5, top: 40, bottom: 4, borderLeft: 1, borderColor: 'divider' }}
                      />
                    )}
                    <Box
                      aria-hidden="true"
                      sx={{
                        width: 36,
                        height: 36,
                        display: 'grid',
                        placeItems: 'center',
                        borderRadius: '50%',
                        border: 1,
                        borderColor: last ? 'lamp.dark' : 'dividerStrong',
                        bgcolor: last ? 'lamp.main' : 'background.subtle',
                        color: last ? tokens.ink : 'text.primary',
                        fontFamily: fonts.mono,
                        fontSize: 14,
                        fontWeight: 600,
                      }}
                    >
                      {i + 1}
                    </Box>
                    <Box sx={{ pb: last ? 0 : 3, pt: 0.75, minWidth: 0 }}>
                      <Typography variant="h6" component="h3" sx={{ mb: 0.5 }}>
                        <Box component="span" sx={visuallyHidden}>
                          Step {i + 1}:{' '}
                        </Box>
                        {step.title}
                      </Typography>
                      <Typography color="text.secondary" sx={{ lineHeight: 1.7 }}>
                        {step.body}
                      </Typography>
                    </Box>
                  </Box>
                );
              })}
            </Box>
          </Box>

          <Stack spacing={2.5} sx={{ position: { md: 'sticky' }, top: { md: HEADER_HEIGHT + 28 }, minWidth: 0 }}>
            <HookSnippet />
            <Paper variant="outlined" sx={{ p: 2.5, borderLeft: 3, borderLeftColor: 'lamp.main', display: 'flex', gap: 2 }}>
              <ShieldOutlinedIcon aria-hidden="true" sx={{ color: 'text.primary', mt: '2px' }} />
              <Box>
                <Typography variant="h6" component="h3" sx={{ mb: 0.75 }}>
                  Fails closed, on purpose
                </Typography>
                <Typography color="text.secondary" sx={{ lineHeight: 1.7 }}>
                  The push is blocked if the script can’t be downloaded, its SHA-256 doesn’t match the pinned hash, or
                  the scan itself fails. A hook that silently stops running would stop protecting you. Results arrive by
                  email.
                </Typography>
              </Box>
            </Paper>
          </Stack>
        </Box>
      </Container>
    </Box>
  );
}
