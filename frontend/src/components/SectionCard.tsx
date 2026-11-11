import { useId, type ReactNode } from 'react';
import Box from '@mui/material/Box';
import Paper from '@mui/material/Paper';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import type { SxProps, Theme } from '@mui/material/styles';

export interface SectionCardProps {
  title: ReactNode;
  description?: ReactNode;
  action?: ReactNode;
  icon?: ReactNode;
  children: ReactNode;
  disablePadding?: boolean;
  titleComponent?: 'h2' | 'h3';
  id?: string;
  sx?: SxProps<Theme>;
}

export function SectionCard({
  title,
  description,
  action,
  icon,
  children,
  disablePadding = false,
  titleComponent = 'h2',
  id,
  sx,
}: SectionCardProps) {
  const autoId = useId();
  const titleId = `${id ?? autoId}-title`;
  return (
    <Paper component="section" variant="outlined" aria-labelledby={titleId} id={id} sx={[{ overflow: 'hidden' }, ...(Array.isArray(sx) ? sx : [sx])]}>
      <Stack
        direction="row"
        useFlexGap
        sx={{
          px: { xs: 2, sm: 2.5 },
          py: 2,
          gap: 2,
          alignItems: 'flex-start',
          justifyContent: 'space-between',
          flexWrap: 'wrap',
          borderBottom: 1,
          borderColor: 'divider',
        }}
      >
        <Stack direction="row" spacing={1.25} sx={{ minWidth: 0, flex: '1 1 260px', alignItems: 'flex-start' }}>
          {icon ? (
            <Box sx={{ color: 'text.secondary', display: 'inline-flex', mt: 0.25, '& svg': { fontSize: 20 } }} aria-hidden>
              {icon}
            </Box>
          ) : null}
          <Box sx={{ minWidth: 0 }}>
            <Typography variant="h6" component={titleComponent} id={titleId}>
              {title}
            </Typography>
            {description ? (
              <Typography variant="body2" color="text.secondary" sx={{ mt: 0.25, maxWidth: 680 }}>
                {description}
              </Typography>
            ) : null}
          </Box>
        </Stack>
        {action ? <Stack direction="row" spacing={1} sx={{ flexShrink: 0, alignItems: 'center' }}>{action}</Stack> : null}
      </Stack>
      <Box sx={disablePadding ? undefined : { p: { xs: 2, sm: 2.5 } }}>{children}</Box>
    </Paper>
  );
}
