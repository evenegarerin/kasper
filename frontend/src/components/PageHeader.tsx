import { useRef, useState, type ReactNode } from 'react';
import Box from '@mui/material/Box';
import Stack from '@mui/material/Stack';
import Tooltip from '@mui/material/Tooltip';
import Typography from '@mui/material/Typography';
import type { SxProps, Theme } from '@mui/material/styles';
import { BreakableText } from './BreakableText';

export interface PageHeaderProps {
  title: string;
  eyebrow?: ReactNode;
  subtitle?: ReactNode;
  actions?: ReactNode;
  breadcrumbs?: ReactNode;
  meta?: ReactNode;
  titleComponent?: 'h1' | 'h2';
  sx?: SxProps<Theme>;
}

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

export function BreakableUrl({ url }: { url: string }) {
  return <BreakableText text={url} breakAfter="/" />;
}
