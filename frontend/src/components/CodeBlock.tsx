import Box from '@mui/material/Box';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { fonts, tokens } from '../theme/theme';
import { CopyButton } from './CopyButton';

interface CodeBlockProps {
  code: string;
  /** Shown in the header bar, e.g. ".git/hooks/pre-push". */
  title?: string;
  copyLabel?: string;
  /** Shows placeholder lines instead of `code` and disables copying. */
  loading?: boolean;
  /** Number of placeholder lines while loading. */
  loadingLines?: number;
}

/** Always-dark code panel with a copy button; long lines scroll inside the block. */
export function CodeBlock({ code, title, copyLabel = 'Copy code', loading = false, loadingLines = 6 }: CodeBlockProps) {
  return (
    <Box
      sx={{
        bgcolor: tokens.night,
        color: tokens.nightText,
        borderRadius: 2,
        border: 1,
        borderColor: tokens.nightRule,
        overflow: 'hidden',
      }}
    >
      <Stack
        direction="row"
        sx={{
          alignItems: 'center',
          justifyContent: 'space-between',
          px: 2,
          py: 0.5,
          borderBottom: 1,
          borderColor: tokens.nightRule,
          minHeight: 40,
        }}
      >
        <Typography component="span" sx={{ fontFamily: fonts.mono, fontSize: 12.5, color: tokens.nightMuted }}>
          {title ?? 'shell'}
        </Typography>
        <CopyButton text={code} label={copyLabel} disabled={loading} />
      </Stack>
      {loading ? (
        <Box role="status" aria-label={title ? `Loading ${title}` : 'Loading code'} sx={{ p: 2 }}>
          {Array.from({ length: loadingLines }, (_, i) => (
            <Skeleton
              key={i}
              variant="text"
              width={i === 0 || i === loadingLines - 1 ? '12%' : `${[78, 64, 92, 70, 85][i % 5]}%`}
              sx={{ bgcolor: tokens.nightRule, fontSize: 13.5, lineHeight: 1.65 }}
            />
          ))}
        </Box>
      ) : (
        <Box
          component="pre"
          tabIndex={0}
          aria-label={title ? `Code: ${title}` : 'Code'}
          sx={{
            m: 0,
            p: 2,
            overflowX: 'auto',
            fontFamily: fonts.mono,
            fontSize: 13.5,
            lineHeight: 1.65,
            '&:focus-visible': { outline: `2px solid ${tokens.lamp}`, outlineOffset: -2 },
          }}
        >
          <code>{code}</code>
        </Box>
      )}
    </Box>
  );
}
