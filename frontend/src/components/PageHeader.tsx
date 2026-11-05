import { useRef, useState, type ReactNode } from 'react';
import Box from '@mui/material/Box';
import Stack from '@mui/material/Stack';
import Tooltip from '@mui/material/Tooltip';
import Typography from '@mui/material/Typography';
import type { SxProps, Theme } from '@mui/material/styles';

export interface PageHeaderProps {
  title: string;
  /** Short context label above the title, e.g. "Repository". Use sparingly, only when it adds context. */
  eyebrow?: ReactNode;
  /**
   * One sentence under the title. Unbreakable strings (URLs) wrap instead of overflowing; for URLs,
   * pass `<BreakableUrl url={url} />` so the line breaks after slashes rather than mid-word.
   */
  subtitle?: ReactNode;
  /** Right-aligned actions (buttons). They never wrap their labels and drop below the title on narrow screens. */
  actions?: ReactNode;
  /** Rendered above everything, e.g. an MUI `<Breadcrumbs>`. */
  breadcrumbs?: ReactNode;
  /** A row under the subtitle for status and metadata (FindingSummary, branch select, last scan). */
  meta?: ReactNode;
  /** Heading element. Default h1. */
  titleComponent?: 'h1' | 'h2';
  sx?: SxProps<Theme>;
}

/** Page title block for `/app/**`. Long titles truncate to one line and show the full text in a tooltip. */
export function PageHeader({ title, eyebrow, subtitle, actions, breadcrumbs, meta, titleComponent = 'h1', sx }: PageHeaderProps) {
  const titleRef = useRef<HTMLHeadingElement>(null);
  const [tooltipOpen, setTooltipOpen] = useState(false);

  const openIfTruncated = () => {
    const el = titleRef.current;
    if (el && el.scrollWidth > el.clientWidth) setTooltipOpen(true);
  };

  return (
    <Box component="header" sx={[{ minWidth: 0 }, ...(Array.isArray(sx) ? sx : [sx])]}>
      {breadcrumbs ? <Box sx={{ mb: 1.5 }}>{breadcrumbs}</Box> : null}
      <Stack
        direction={{ xs: 'column', md: 'row' }}
        useFlexGap
        sx={{ gap: { xs: 2, md: 3 }, alignItems: { xs: 'stretch', md: 'flex-end' }, justifyContent: 'space-between' }}
      >
        <Box sx={{ minWidth: 0, flex: '1 1 auto' }}>
          {eyebrow ? (
            <Typography variant="eyebrow" color="text.secondary" sx={{ display: 'block', mb: 0.75 }}>
              {eyebrow}
            </Typography>
          ) : null}
          <Tooltip title={title} open={tooltipOpen} onOpen={openIfTruncated} onClose={() => setTooltipOpen(false)} placement="bottom-start">
            <Typography ref={titleRef} variant="h4" component={titleComponent} noWrap>
              {title}
            </Typography>
          </Tooltip>
          {subtitle ? (
            <Typography color="text.secondary" sx={{ mt: 0.75, maxWidth: 720, overflowWrap: 'anywhere' }}>
              {subtitle}
            </Typography>
          ) : null}
        </Box>
        {actions ? (
          <Stack direction="row" useFlexGap sx={{ gap: 1, flexWrap: 'wrap', flexShrink: 0, alignItems: 'center' }}>
            {actions}
          </Stack>
        ) : null}
      </Stack>
      {meta ? (
        <Stack direction="row" useFlexGap sx={{ mt: 2, gap: { xs: 1, sm: 2 }, flexWrap: 'wrap', alignItems: 'center' }}>
          {meta}
        </Stack>
      ) : null}
    </Box>
  );
}

/** A URL with line-break opportunities after each `/`, so it wraps at path segments instead of mid-word. */
export function BreakableUrl({ url }: { url: string }) {
  return <>{url.split(/(?<=\/)(?!\/)/).flatMap((part, i) => (i === 0 ? [part] : [<wbr key={i} />, part]))}</>;
}
