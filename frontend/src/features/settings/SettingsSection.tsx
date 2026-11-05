import type { ReactNode } from 'react';
import Box from '@mui/material/Box';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';

interface SettingsSectionProps {
  id: string;
  title: string;
  description: ReactNode;
  action?: ReactNode;
  children: ReactNode;
}

export function SettingsSection({ id, title, description, action, children }: SettingsSectionProps) {
  return (
    <Box component="section" aria-labelledby={`${id}-title`} id={id} sx={{ scrollMarginTop: 80 }}>
      <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2} sx={{ justifyContent: 'space-between', alignItems: { sm: 'flex-end' }, mb: 2 }}>
        <Box>
          <Typography id={`${id}-title`} variant="h5" component="h2">
            {title}
          </Typography>
          <Typography color="text.secondary" variant="body2" sx={{ maxWidth: 640 }}>
            {description}
          </Typography>
        </Box>
        {action}
      </Stack>
      {children}
    </Box>
  );
}
