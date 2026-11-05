import { useState, type FormEvent } from 'react';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import Box from '@mui/material/Box';
import IconButton from '@mui/material/IconButton';
import List from '@mui/material/List';
import ListItem from '@mui/material/ListItem';
import ListItemText from '@mui/material/ListItemText';
import Stack from '@mui/material/Stack';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import Tooltip from '@mui/material/Tooltip';
import AddIcon from '@mui/icons-material/Add';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutlined';
import VerifiedOutlinedIcon from '@mui/icons-material/VerifiedOutlined';
import MailOutlinedIcon from '@mui/icons-material/MailOutlined';
import MarkEmailUnreadOutlinedIcon from '@mui/icons-material/MarkEmailUnreadOutlined';
import { useAddEmail, useRemoveEmail } from '../../api/queries';
import type { User } from '../../api/types';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { errorMessage } from '../../components/errors';
import { useNotify } from '../../components/notifyContext';
import { ToneBadge } from '../../components/ToneBadge';
import { SettingsSection } from './SettingsSection';

export function EmailsSection({ user }: { user: User }) {
  const [email, setEmail] = useState('');
  const [toRemove, setToRemove] = useState<string | null>(null);
  const add = useAddEmail();
  const remove = useRemoveEmail();
  const notify = useNotify();

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    const value = email.trim();
    if (!value) return;
    add.mutate(value, {
      onSuccess: () => {
        notify(`We sent a verification link to ${value}.`);
        setEmail('');
      },
    });
  };

  return (
    <SettingsSection
      id="emails"
      title="Email addresses"
      icon={<MailOutlinedIcon />}
      description="Pushes are matched to your account by git config user.email, which must be verified here."
      disablePadding
    >
      <List aria-label="Email addresses" disablePadding>
        {user.emails.map((e, i) => {
          const primary = e.email === user.email;
          return (
            <ListItem
              key={e.email}
              divider={i < user.emails.length - 1}
              sx={{ px: { xs: 2, sm: 2.5 }, py: 1.5, alignItems: 'flex-start' }}
              secondaryAction={
                primary ? undefined : (
                  <Tooltip title={`Remove ${e.email}`}>
                    <IconButton edge="end" aria-label={`Remove ${e.email}`} onClick={() => setToRemove(e.email)} sx={{ '&:hover': { color: 'error.main' } }}>
                      <DeleteOutlineIcon />
                    </IconButton>
                  </Tooltip>
                )
              }
            >
              <Box
                aria-hidden
                sx={{
                  display: { xs: 'none', sm: 'inline-grid' },
                  placeItems: 'center',
                  width: 36,
                  height: 36,
                  mr: 1.5,
                  flexShrink: 0,
                  borderRadius: 2,
                  bgcolor: 'background.subtle',
                  border: 1,
                  borderColor: 'divider',
                  color: 'text.secondary',
                  '& svg': { fontSize: 18 },
                }}
              >
                <MailOutlinedIcon />
              </Box>
              <ListItemText
                sx={{ my: 0, minWidth: 0 }}
                primary={e.email}
                secondary={
                  <Stack component="span" direction="row" useFlexGap sx={{ mt: 0.75, gap: 0.75, flexWrap: 'wrap' }}>
                    {e.verified ? (
                      <ToneBadge tone="ok" label="Verified" icon={<VerifiedOutlinedIcon aria-hidden sx={{ fontSize: 14, ml: -0.25 }} />} />
                    ) : (
                      <ToneBadge
                        tone="moderate"
                        label="Not verified: check your inbox"
                        icon={<MarkEmailUnreadOutlinedIcon aria-hidden sx={{ fontSize: 14, ml: -0.25 }} />}
                        sx={{ whiteSpace: 'normal', height: 'auto', minHeight: 22, py: 0.25 }}
                      />
                    )}
                    {primary ? <ToneBadge tone="unrated" emphasis="outline" icon={false} label="Primary" /> : null}
                  </Stack>
                }
                slotProps={{ primary: { sx: { fontWeight: 650, wordBreak: 'break-all' } }, secondary: { component: 'span' } }}
              />
            </ListItem>
          );
        })}
      </List>

      <Box sx={{ px: { xs: 2, sm: 2.5 }, py: 2, borderTop: 1, borderColor: 'divider', bgcolor: 'background.subtle' }}>
        <Stack component="form" direction={{ xs: 'column', sm: 'row' }} spacing={1.5} onSubmit={onSubmit} noValidate sx={{ maxWidth: 560 }}>
          <TextField
            label="Add an email address"
            type="email"
            size="small"
            autoComplete="email"
            value={email}
            onChange={(ev) => setEmail(ev.target.value)}
            sx={{ '& .MuiInputBase-root': { bgcolor: 'background.paper' } }}
          />
          <Button type="submit" variant="outlined" startIcon={<AddIcon />} disabled={add.isPending || !email.trim()} sx={{ flexShrink: 0 }}>
            Add address
          </Button>
        </Stack>
        <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>
          We’ll email a verification link to the new address.
        </Typography>
        {add.error ? (
          <Alert severity="error" sx={{ mt: 1.5, maxWidth: 560 }}>
            {errorMessage(add.error, 'Could not add this address.')}
          </Alert>
        ) : null}
      </Box>

      <ConfirmDialog
        open={toRemove !== null}
        title={`Remove ${toRemove ?? ''}?`}
        confirmLabel="Remove address"
        pending={remove.isPending}
        error={remove.error ? errorMessage(remove.error) : null}
        onClose={() => {
          setToRemove(null);
          remove.reset();
        }}
        onConfirm={() => {
          if (!toRemove) return;
          remove.mutate(toRemove, {
            onSuccess: () => {
              notify(`Removed ${toRemove}.`);
              setToRemove(null);
            },
          });
        }}
      >
        Pushes made with this address as git user.email will no longer be accepted for your account.
      </ConfirmDialog>
    </SettingsSection>
  );
}
