import Box from '@mui/material/Box';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { keyframes } from '@mui/material/styles';
import { fonts, tokens } from '../../theme/theme';
import { visuallyHidden } from '../../components/a11y';

const arrive = keyframes`
  from { opacity: 0; transform: translateY(10px); }
  to { opacity: 1; transform: none; }
`;

interface Entry {
  day: string;
  title: string;
  detail: string;
  tone: 'push' | 'mail' | 'alert' | 'quiet';
}

/** An illustrative timeline for one example repository. Not real data. */
const ENTRIES: Entry[] = [
  { day: 'Day 0', title: 'git push origin main', detail: 'Hook passes its hash check, sends the dependency list', tone: 'push' },
  { day: 'Day 0', title: 'Report in your inbox', detail: '2 advisories, nothing end-of-life', tone: 'mail' },
  { day: '', title: 'No pushes since', detail: 'Your technology list stays on file and keeps being checked', tone: 'quiet' },
  { day: 'Day 97', title: 'node 18 reached end of life', detail: 'Runtime in Dockerfile: node:18-alpine', tone: 'alert' },
  { day: 'Day 214', title: 'New advisory: lodash 4.17.20', detail: 'Transitive, via a package you never chose', tone: 'alert' },
];

const dotColor: Record<Entry['tone'], string> = {
  push: tokens.nightText,
  mail: tokens.nightMuted,
  alert: tokens.lamp,
  quiet: 'transparent',
};

export function WatchLog() {
  return (
    <Box
      component="figure"
      aria-label="Example: what Kasper sends you over time for one repository"
      sx={{
        m: 0,
        bgcolor: tokens.ink,
        color: tokens.nightText,
        borderRadius: 3,
        border: 1,
        borderColor: tokens.nightRule,
        p: { xs: 3, sm: 4 },
        boxShadow: '0 30px 60px -30px rgba(14, 23, 38, 0.55)',
      }}
    >
      <Stack direction="row" sx={{ justifyContent: 'space-between', alignItems: 'baseline', mb: 3, gap: 2 }}>
        <Typography component="figcaption" sx={{ fontWeight: 650, fontSize: 15 }}>
          Watch log
        </Typography>
        <Typography sx={{ fontFamily: fonts.mono, fontSize: 12.5, color: tokens.nightMuted }}>
          acme/storefront-web · main
        </Typography>
      </Stack>
      <Box component="ol" sx={{ listStyle: 'none', m: 0, p: 0, position: 'relative' }}>
        <Box
          aria-hidden="true"
          sx={{ position: 'absolute', left: 79, top: 8, bottom: 8, borderLeft: `1px dashed ${tokens.nightRule}` }}
        />
        {ENTRIES.map((entry, i) => (
          <Box
            component="li"
            key={`${entry.day}-${entry.title}`}
            sx={{
              display: 'grid',
              gridTemplateColumns: '64px 32px 1fr',
              alignItems: 'start',
              py: entry.tone === 'quiet' ? 2.5 : 1.5,
              opacity: 0,
              animation: `${arrive} 420ms cubic-bezier(0.2, 0.7, 0.2, 1) forwards`,
              animationDelay: `${150 + i * 140}ms`,
              '@media (prefers-reduced-motion: reduce)': { animation: 'none', opacity: 1 },
            }}
          >
            <Typography
              sx={{
                fontFamily: fonts.mono,
                fontSize: 12.5,
                color: entry.tone === 'alert' ? tokens.lamp : tokens.nightMuted,
                pt: '3px',
                fontVariantNumeric: 'tabular-nums',
              }}
            >
              {entry.day}
            </Typography>
            <Box sx={{ display: 'flex', justifyContent: 'center', pt: '7px' }} aria-hidden="true">
              <Box
                sx={{
                  width: entry.tone === 'alert' ? 12 : 9,
                  height: entry.tone === 'alert' ? 12 : 9,
                  mt: entry.tone === 'alert' ? '-1px' : 0,
                  borderRadius: '50%',
                  bgcolor: dotColor[entry.tone],
                  boxShadow: entry.tone === 'alert' ? `0 0 0 5px rgba(255, 201, 60, 0.18)` : 'none',
                }}
              />
            </Box>
            <Box>
              <Typography
                sx={{
                  fontWeight: entry.tone === 'quiet' ? 500 : 650,
                  fontSize: entry.tone === 'quiet' ? 14 : 16,
                  fontStyle: entry.tone === 'quiet' ? 'italic' : 'normal',
                  color: entry.tone === 'quiet' ? tokens.nightMuted : 'inherit',
                  fontFamily: entry.tone === 'push' ? fonts.mono : undefined,
                }}
              >
                {entry.tone === 'alert' ? <Box component="span" sx={visuallyHidden}>Alert email: </Box> : null}
                {entry.title}
              </Typography>
              <Typography sx={{ fontSize: 14, color: tokens.nightMuted, mt: 0.25 }}>{entry.detail}</Typography>
            </Box>
          </Box>
        ))}
      </Box>
    </Box>
  );
}
