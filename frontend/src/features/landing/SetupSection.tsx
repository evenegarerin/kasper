import type { ReactNode } from 'react';
import { Link as RouterLink } from 'react-router';
import Alert from '@mui/material/Alert';
import Box from '@mui/material/Box';
import Container from '@mui/material/Container';
import Link from '@mui/material/Link';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { CodeBlock } from '../../components/CodeBlock';
import { config, hookSnippet } from '../../config';
import { fonts } from '../../theme/theme';
import { visuallyHidden } from '../../components/a11y';

const PLACEHOLDER_HASH = 'REPLACE_WITH_RELEASE_HASH';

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
        bgcolor: 'background.sunken',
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
        Paste the snippet into <Cmd>.git/hooks/pre-push</Cmd> (start a new file with <Cmd>#!/bin/sh</Cmd>), then run{' '}
        <Cmd>chmod +x .git/hooks/pre-push</Cmd>
      </>
    ),
  },
];

export function SetupSection() {
  const snippet = hookSnippet();
  return (
    <Box component="section" id="setup" aria-labelledby="setup-title" sx={{ py: { xs: 10, md: 14 }, scrollMarginTop: 72 }}>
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
            <Typography id="setup-title" variant="h2" sx={{ fontSize: 'clamp(2.2rem, 4.5vw, 3.4rem)', mb: 2 }}>
              Five minutes, once per repository
            </Typography>
            <Typography color="text.secondary" sx={{ fontSize: 18, mb: 5, maxWidth: 460 }}>
              No CI changes, no app to install. Git runs the hook before every push.
            </Typography>
            <Box component="ol" sx={{ listStyle: 'none', p: 0, m: 0, counterReset: 'step' }}>
              {STEPS.map((step, i) => (
                <Box
                  component="li"
                  key={step.title}
                  sx={{
                    display: 'grid',
                    gridTemplateColumns: '40px 1fr',
                    columnGap: 2,
                    py: 2,
                    borderTop: 1,
                    borderColor: 'divider',
                  }}
                >
                  <Typography
                    aria-hidden="true"
                    sx={{ fontFamily: fonts.mono, fontSize: 14, color: 'text.secondary', pt: '2px' }}
                  >
                    {i + 1}
                  </Typography>
                  <Box>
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
              ))}
            </Box>
          </Box>

          <Stack spacing={3} sx={{ position: { md: 'sticky' }, top: { md: 96 }, minWidth: 0 }}>
            <CodeBlock code={snippet} title=".git/hooks/pre-push" copyLabel="Copy hook snippet" />
            {config.hookSha256 === PLACEHOLDER_HASH ? (
              <Alert severity="warning" variant="outlined">
                This build has no release hash configured (<Cmd>VITE_HOOK_SHA256</Cmd>). The snippet will refuse to run
                until it does.
              </Alert>
            ) : null}
            <Box sx={{ borderLeft: 3, borderColor: 'lamp.main', pl: 2.5, py: 0.5 }}>
              <Typography variant="h6" component="h3" sx={{ mb: 1 }}>
                Fails closed, on purpose
              </Typography>
              <Typography color="text.secondary" sx={{ lineHeight: 1.7 }}>
                The push is blocked if the script can’t be downloaded, its SHA-256 doesn’t match the pinned hash, or the
                scan itself fails. A hook that silently stops running would stop protecting you. Results arrive by
                email.
              </Typography>
            </Box>
          </Stack>
        </Box>
      </Container>
    </Box>
  );
}
