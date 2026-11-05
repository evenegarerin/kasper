import { useState, type FormEvent } from 'react';
import Alert from '@mui/material/Alert';
import Button from '@mui/material/Button';
import Chip from '@mui/material/Chip';
import IconButton from '@mui/material/IconButton';
import List from '@mui/material/List';
import ListItem from '@mui/material/ListItem';
import ListItemText from '@mui/material/ListItemText';
import Paper from '@mui/material/Paper';
import Stack from '@mui/material/Stack';
import TextField from '@mui/material/TextField';
import Tooltip from '@mui/material/Tooltip';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutlined';
import VerifiedOutlinedIcon from '@mui/icons-material/VerifiedOutlined';
import HourglassEmptyIcon from '@mui/icons-material/HourglassEmpty';
import { useAddEmail, useRemoveEmail } from '../../api/queries';
import type { User } from '../../api/types';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { errorMessage } from '../../components/errors';
import { useNotify } from '../../components/notifyContext';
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
      description="Pushes are matched to your account by git config user.email, which must be verified here."
    >
      <Paper variant="outlined">
        <List aria-label="Email addresses" disablePadding>
          {user.emails.map((e, i) => {
            const primary = e.email === user.email;
            return (
              <ListItem
                key={e.email}
                divider={i < user.emails.length - 1}
                secondaryAction={
                  primary ? undefined : (
                    <Tooltip title={`Remove ${e.email}`}>
                      <IconButton edge="end" aria-label={`Remove ${e.email}`} onClick={() => setToRemove(e.email)}>
                        <DeleteOutlineIcon />
                      </IconButton>
                    </Tooltip>
                  )
                }
              >
                <ListItemText
                  primary={e.email}
                  secondary={
                    <Stack component="span" direction="row" spacing={1} sx={{ mt: 0.5 }}>
                      {e.verified ? (
                        <Chip component="span" size="small" color="success" variant="outlined" icon={<VerifiedOutlinedIcon />} label="Verified" />
                      ) : (
                        <Chip component="span" size="small" variant="outlined" icon={<HourglassEmptyIcon />} label="Not verified: check your inbox" />
                      )}
                      {primary ? <Chip component="span" size="small" label="Primary" /> : null}
                    </Stack>
                  }
                  slotProps={{ primary: { sx: { fontWeight: 600, wordBreak: 'break-all' } }, secondary: { component: 'span' } }}
                />
              </ListItem>
            );
          })}
        </List>
      </Paper>

      <Stack component="form" direction={{ xs: 'column', sm: 'row' }} spacing={1.5} onSubmit={onSubmit} noValidate sx={{ mt: 2, maxWidth: 560 }}>
        <TextField
          label="Add an email address"
          type="email"
          size="small"
          autoComplete="email"
          value={email}
          onChange={(ev) => setEmail(ev.target.value)}
        />
        <Button type="submit" variant="outlined" disabled={add.isPending || !email.trim()} sx={{ flexShrink: 0 }}>
          Add address
        </Button>
      </Stack>
      {add.error ? (
        <Alert severity="error" sx={{ mt: 1.5, maxWidth: 560 }}>
          {errorMessage(add.error, 'Could not add this address.')}
        </Alert>
      ) : null}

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
