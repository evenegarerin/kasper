import type { ReactNode } from 'react';
import Box from '@mui/material/Box';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { keyframes } from '@mui/material/styles';
import BedtimeOutlinedIcon from '@mui/icons-material/BedtimeOutlined';
import MailOutlineRoundedIcon from '@mui/icons-material/MailOutlineRounded';
import NotificationsActiveRoundedIcon from '@mui/icons-material/NotificationsActiveRounded';
import UploadRoundedIcon from '@mui/icons-material/UploadRounded';
import { EolBadge, SeverityBadge } from '../../components/SeverityBadge';
import { visuallyHidden } from '../../components/a11y';
import { fonts, radius, tokens } from '../../theme/theme';

const arrive = keyframes`
  from { opacity: 0; transform: translateY(10px); }
  to { opacity: 1; transform: none; }
`;

const pulse = keyframes`
  0% { box-shadow: 0 0 0 0 rgb(255 201 60 / 0.55); }
  70% { box-shadow: 0 0 0 7px rgb(255 201 60 / 0); }
  100% { box-shadow: 0 0 0 0 rgb(255 201 60 / 0); }
`;

interface Entry {
  day: string;
  title: string;
  detail: string;
  tone: 'push' | 'mail' | 'alert' | 'quiet';
  badges?: ReactNode;
}

/** An illustrative timeline for one example repository. Not real data. */
const ENTRIES: Entry[] = [
  { day: 'Day 0', title: 'git push origin main', detail: 'Hook passes its hash check, sends the dependency list', tone: 'push' },
  {
    day: 'Day 0',
    title: 'Report in your inbox',
    detail: '2 advisories, nothing end-of-life',
    tone: 'mail',
    badges: (
      <>
        <SeverityBadge severity="MODERATE" />
        <SeverityBadge severity="LOW" />
      </>
    ),
  },
  { day: '', title: 'No pushes since', detail: 'Your technology list stays on file and keeps being checked', tone: 'quiet' },
  {
    day: 'Day 97',
    title: 'next 13 reached end of life',
    detail: 'Direct dependency in package-lock.json',
    tone: 'alert',
    badges: <EolBadge />,
  },
  {
    day: 'Day 214',
    title: 'New advisory: lodash 4.17.20',
    detail: 'Transitive, via a package you never chose',
    tone: 'alert',
    badges: <SeverityBadge severity="HIGH" />,
  },
];

const ICONS: Record<Entry['tone'], ReactNode> = {
  push: <UploadRoundedIcon />,
  mail: <MailOutlineRoundedIcon />,
  quiet: <BedtimeOutlinedIcon />,
  alert: <NotificationsActiveRoundedIcon />,
};

/**
 * The hero illustration: an always-dark panel. `data-mui-color-scheme="dark"` scopes the dark palette
 * to this subtree, so the severity badges and text tokens use their dark-surface values in both modes.
 */
export function WatchLog() {
  return (
    <Box
      component="figure"
      data-mui-color-scheme="dark"
      aria-label="Example: what Kasper sends you over time for one repository"
      sx={{
        m: 0,
        position: 'relative',
        bgcolor: tokens.ink,
        color: 'text.primary',
        borderRadius: `${radius.xl}px`,
        border: 1,
        borderColor: tokens.nightRuleStrong,
        overflow: 'hidden',
        boxShadow: '0 40px 80px -32px rgb(14 23 38 / 0.6), 0 0 0 1px rgb(255 255 255 / 0.02) inset',
      }}
    >
      <Stack
        direction="row"
        sx={{
          justifyContent: 'space-between',
          alignItems: 'center',
          gap: 2,
          px: { xs: 2.5, sm: 3 },
          py: 1.75,
          borderBottom: 1,
          borderColor: 'divider',
          bgcolor: 'rgb(255 255 255 / 0.02)',
        }}
      >
        <Stack direction="row" sx={{ alignItems: 'center', gap: 1.25, minWidth: 0 }}>
          <Box
            aria-hidden="true"
            sx={{
              width: 8,
              height: 8,
              borderRadius: '50%',
              bgcolor: 'lamp.main',
              flexShrink: 0,
              animation: `${pulse} 2.4s ease-out infinite`,
            }}
          />
          <Typography component="figcaption" sx={{ fontWeight: 680, fontSize: 15 }}>
            Watch log
          </Typography>
        </Stack>
        <Typography
          sx={{ fontFamily: fonts.mono, fontSize: 12.5, color: 'text.secondary', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}
        >
          acme/storefront-web · main
        </Typography>
      </Stack>

      <Box component="ol" sx={{ listStyle: 'none', m: 0, px: { xs: 2, sm: 3 }, pt: 2, pb: 1.5, position: 'relative' }}>
        {ENTRIES.map((entry, i) => {
          const alert = entry.tone === 'alert';
          const quiet = entry.tone === 'quiet';
          const last = i === ENTRIES.length - 1;
          return (
            <Box
              component="li"
              key={`${entry.day}-${entry.title}`}
              sx={{
                display: 'grid',
                gridTemplateColumns: { xs: '52px 32px 1fr', sm: '60px 34px 1fr' },
                columnGap: { xs: 1, sm: 1.5 },
                alignItems: 'start',
                position: 'relative',
                animation: `${arrive} 420ms cubic-bezier(0.2, 0.7, 0.2, 1) both`,
                animationDelay: `${250 + i * 140}ms`,
              }}
            >
              <Typography
                sx={{
                  fontFamily: fonts.mono,
                  fontSize: 12,
                  color: alert ? 'lamp.main' : 'text.secondary',
                  pt: '8px',
                  fontVariantNumeric: 'tabular-nums',
                  whiteSpace: 'nowrap',
                }}
              >
                {entry.day}
              </Typography>
              <Box sx={{ position: 'relative', alignSelf: 'stretch', display: 'flex', justifyContent: 'center' }} aria-hidden="true">
                {last ? null : (
                  <Box
                    sx={{
                      position: 'absolute',
                      top: 34,
                      bottom: 0,
                      left: '50%',
                      borderLeft: 1,
                      borderColor: 'divider',
                      borderLeftStyle: ENTRIES[i + 1]?.tone === 'quiet' || quiet ? 'dashed' : 'solid',
                    }}
                  />
                )}
                <Box
                  sx={{
                    position: 'relative',
                    width: 30,
                    height: 30,
                    mt: '2px',
                    display: 'grid',
                    placeItems: 'center',
                    borderRadius: '50%',
                    border: 1,
                    borderColor: alert ? 'lamp.main' : 'divider',
                    bgcolor: alert ? 'lamp.main' : quiet ? 'transparent' : 'background.raised',
                    color: alert ? tokens.ink : 'text.secondary',
                    boxShadow: alert ? '0 0 0 5px rgb(255 201 60 / 0.14)' : 'none',
                    '& svg': { fontSize: 16 },
                  }}
                >
                  {ICONS[entry.tone]}
                </Box>
              </Box>
              <Box sx={{ minWidth: 0, pb: last ? 1 : quiet ? 3 : 2.25, pt: '5px' }}>
                <Typography
                  sx={{
                    fontWeight: quiet ? 500 : 650,
                    fontSize: quiet ? 14 : 15.5,
                    fontStyle: quiet ? 'italic' : 'normal',
                    color: quiet ? 'text.secondary' : 'text.primary',
                    fontFamily: entry.tone === 'push' ? fonts.mono : undefined,
                    lineHeight: 1.35,
                  }}
                >
                  {alert ? (
                    <Box component="span" sx={visuallyHidden}>
                      Alert email:{' '}
                    </Box>
                  ) : null}
                  {entry.title}
                </Typography>
                <Typography sx={{ fontSize: 13.5, color: 'text.secondary', mt: 0.25, lineHeight: 1.5 }}>{entry.detail}</Typography>
                {entry.badges ? <Stack direction="row" sx={{ gap: 0.75, mt: 1, flexWrap: 'wrap' }}>{entry.badges}</Stack> : null}
              </Box>
            </Box>
          );
        })}
      </Box>
      <Typography
        sx={{ px: { xs: 2.5, sm: 3 }, py: 1.25, borderTop: 1, borderColor: 'divider', fontSize: 12, color: 'text.secondary' }}
      >
        Illustration for an example repository, not real data.
      </Typography>
    </Box>
  );
}
