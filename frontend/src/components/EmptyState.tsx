import type { ReactNode } from 'react';
import Box from '@mui/material/Box';
import Paper from '@mui/material/Paper';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import type { SxProps, Theme } from '@mui/material/styles';

export interface EmptyStateProps {
  icon?: ReactNode;
  title: string;
  description?: ReactNode;
  actions?: ReactNode;
  variant?: 'card' | 'plain';
  titleComponent?: 'h2' | 'h3';
  align?: 'start' | 'center';
  sx?: SxProps<Theme>;
}

export function EmptyState({
  icon,
  title,
  description,
  actions,
  variant = 'card',
  titleComponent = 'h2',
  align = 'start',
  sx,
}: EmptyStateProps) {
  const centered = align === 'center';
  const content = (
    <Stack spacing={2} sx={{ alignItems: centered ? 'center' : 'flex-start', textAlign: centered ? 'center' : 'left' }}>
      {icon ? (
        <Box
          aria-hidden
          sx={{
            position: 'relative',
            display: 'inline-grid',
            placeItems: 'center',
            width: 52,
            height: 52,
            borderRadius: 2.5,
            bgcolor: 'background.subtle',
            border: 1,
            borderColor: 'divider',
            color: 'text.primary',
            '& svg': { fontSize: 26 },
            '&::after': {
              content: '""',
              position: 'absolute',
              top: -4,
              right: -4,
              width: 12,
              height: 12,
              borderRadius: '50%',
              bgcolor: 'lamp.main',
              boxShadow: '0 0 0 3px var(--mui-palette-background-paper), 0 0 14px 2px rgb(var(--mui-palette-lamp-mainChannel) / 0.55)',
            },
          }}
        >
          {icon}
        </Box>
      ) : null}
      <Box>
        <Typography variant="h5" component={titleComponent} gutterBottom={Boolean(description)}>
          {title}
        </Typography>
        {description ? (
          <Typography component="div" color="text.secondary" sx={{ maxWidth: 560, mx: centered ? 'auto' : 0 }}>
            {description}
          </Typography>
        ) : null}
      </Box>
      {actions ? (
        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} sx={{ pt: 0.5, width: { xs: '100%', sm: 'auto' } }}>
          {actions}
        </Stack>
      ) : null}
    </Stack>
  );
  if (variant === 'plain') {
    return <Box sx={[{ py: { xs: 4, md: 6 }, px: 2 }, ...(Array.isArray(sx) ? sx : [sx])]}>{content}</Box>;
  }
  return (
    <Paper variant="outlined" sx={[{ p: { xs: 3, md: 5 } }, ...(Array.isArray(sx) ? sx : [sx])]}>
      {content}
    </Paper>
  );
}
