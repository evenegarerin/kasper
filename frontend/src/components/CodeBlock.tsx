import Box from '@mui/material/Box';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { fonts, tokens } from '../theme/theme';
import { CopyButton } from './CopyButton';

interface CodeBlockProps {
  code: string;
  /** Shown in the header bar, e.g. ".git/hooks/pre-push". */
  title?: string;
  copyLabel?: string;
}

/** Always-dark code panel with a copy button; long lines scroll inside the block. */
export function CodeBlock({ code, title, copyLabel = 'Copy code' }: CodeBlockProps) {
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
        <CopyButton text={code} label={copyLabel} />
      </Stack>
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
    </Box>
  );
}
