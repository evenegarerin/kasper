import { Fragment, type ReactNode } from 'react';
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
  /**
   * Decoration rendered at the end of a line, keyed by zero-based line index. It is not part of the
   * copied text: the Copy button copies `code` as is, and a marker should carry no text content of its
   * own (draw it with CSS generated content, see {@link CodeLineMarker}) so manual selection skips it too.
   */
  lineMarkers?: Record<number, ReactNode>;
}

/** Renders `code` line by line with the given markers after their lines; its text content equals `code`. */
function annotatedCode(code: string, lineMarkers: Record<number, ReactNode>) {
  const lines = code.split('\n');
  return lines.map((line, i) => (
    <Fragment key={i}>
      {line}
      {lineMarkers[i]}
      {i < lines.length - 1 ? '\n' : null}
    </Fragment>
  ));
}

/** Always-dark code panel with a copy button; long lines scroll inside the block. */
export function CodeBlock({ code, title, copyLabel = 'Copy code', loading = false, loadingLines = 6, lineMarkers }: CodeBlockProps) {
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
          <code>{lineMarkers ? annotatedCode(code, lineMarkers) : code}</code>
        </Box>
      )}
    </Box>
  );
}

interface CodeLineMarkerProps {
  /** Shown as a small superscript, e.g. a footnote number. Drawn by CSS, so it is never selected or copied. */
  label: string;
  /** Turns the marker into a link, e.g. "#fn-1" for a footnote. */
  href?: string;
  /** Accessible name, e.g. "Footnote 1". Without it the marker is hidden from assistive technology. */
  ariaLabel?: string;
}

/**
 * A superscript marker for {@link CodeBlock}'s `lineMarkers`. It has no text content (the label comes
 * from `::after`) and zero width, so it changes neither the selected text nor the line's scroll width.
 */
export function CodeLineMarker({ label, href, ariaLabel }: CodeLineMarkerProps) {
  return (
    <Box
      component={href ? 'a' : 'span'}
      href={href}
      aria-label={ariaLabel}
      aria-hidden={ariaLabel ? undefined : true}
      data-marker={label}
      sx={{
        display: 'inline-block',
        width: 0,
        overflow: 'visible',
        verticalAlign: 'super',
        lineHeight: 0,
        userSelect: 'none',
        textDecoration: 'none',
        color: tokens.lamp,
        '&::after': {
          content: 'attr(data-marker)',
          pl: '3px',
          fontFamily: fonts.mono,
          fontSize: 10.5,
          fontWeight: 700,
        },
        '&:hover::after': { textDecoration: 'underline' },
        '&:focus-visible': { outline: 'none' },
        '&:focus-visible::after': { outline: `2px solid ${tokens.lamp}`, outlineOffset: 1, borderRadius: '2px' },
      }}
    />
  );
}
