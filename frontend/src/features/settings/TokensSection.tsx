import { useId, useState, type FormEvent } from 'react';
import Alert from '@mui/material/Alert';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Dialog from '@mui/material/Dialog';
import DialogActions from '@mui/material/DialogActions';
import DialogContent from '@mui/material/DialogContent';
import DialogTitle from '@mui/material/DialogTitle';
import IconButton from '@mui/material/IconButton';
import Stack from '@mui/material/Stack';
import Table from '@mui/material/Table';
import TableBody from '@mui/material/TableBody';
import TableCell from '@mui/material/TableCell';
import TableContainer from '@mui/material/TableContainer';
import TableHead from '@mui/material/TableHead';
import TableRow from '@mui/material/TableRow';
import TextField from '@mui/material/TextField';
import Tooltip from '@mui/material/Tooltip';
import Typography from '@mui/material/Typography';
import AddIcon from '@mui/icons-material/Add';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutlined';
import KeyOutlinedIcon from '@mui/icons-material/KeyOutlined';
import { useCreateToken, useDeleteToken, useTokens } from '../../api/queries';
import type { ApiToken, CreatedApiToken } from '../../api/types';
import { CodeBlock } from '../../components/CodeBlock';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { CopyButton } from '../../components/CopyButton';
import { errorMessage } from '../../components/errors';
import { EmptyState } from '../../components/EmptyState';
import { formatDate, formatDateTime, formatRelative } from '../../components/format';
import { useNotify } from '../../components/notifyContext';
import { QueryError } from '../../components/QueryState';
import { TableSkeleton } from '../../components/Skeletons';
import { gitConfigTokenCommand } from '../../config';
import { fonts } from '../../theme/theme';
import { SettingsSection } from './SettingsSection';
import { visuallyHidden } from '../../components/a11y';

/** Two-step dialog: name the token, then show the secret exactly once. */
export function CreateTokenDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const titleId = useId();
  const [name, setName] = useState('');
  const [created, setCreated] = useState<CreatedApiToken | null>(null);
  const create = useCreateToken();

  const handleClose = () => {
    onClose();
    setName('');
    setCreated(null);
    create.reset();
  };

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (!name.trim()) return;
    create.mutate(name.trim(), { onSuccess: setCreated });
  };

  return (
    <Dialog
      open={open}
      onClose={created ? undefined : handleClose}
      aria-labelledby={titleId}
    >
      {created ? (
        <>
          <DialogTitle id={titleId}>Token “{created.name}” created</DialogTitle>
          <DialogContent>
            <Stack spacing={2.5}>
              <Alert severity="warning">Copy it now. You won’t be able to see this token again.</Alert>
              <Box component="section" aria-labelledby={`${titleId}-token`}>
                <Box sx={{ border: 1, borderColor: 'dividerStrong', borderRadius: 2.5, overflow: 'hidden', boxShadow: 1 }}>
                  <Stack
                    direction="row"
                    sx={{ alignItems: 'center', justifyContent: 'space-between', gap: 1, pl: 2, pr: 1, py: 0.75, bgcolor: 'background.subtle', borderBottom: 1, borderColor: 'divider' }}
                  >
                    <Stack direction="row" spacing={1} sx={{ alignItems: 'center', minWidth: 0 }}>
                      <KeyOutlinedIcon aria-hidden sx={{ fontSize: 18, color: 'text.secondary' }} />
                      <Typography id={`${titleId}-token`} variant="subtitle2" component="h3">
                        Token
                      </Typography>
                    </Stack>
                    <CopyButton text={created.token} label="Copy token" variant="button" />
                  </Stack>
                  <Box
                    component="code"
                    aria-label="New token"
                    sx={{
                      display: 'block',
                      px: 2,
                      py: 1.75,
                      fontFamily: fonts.mono,
                      fontSize: 15,
                      fontWeight: 500,
                      letterSpacing: '0.01em',
                      wordBreak: 'break-all',
                      userSelect: 'all',
                      bgcolor: 'background.paper',
                      // The lamp: a lit edge marks the one-time secret.
                      borderLeft: 3,
                      borderLeftColor: 'lamp.main',
                    }}
                  >
                    {created.token}
                  </Box>
                </Box>
              </Box>
              <Box>
                <Typography variant="subtitle2" component="h3" sx={{ mb: 1 }}>
                  Configure git on this machine
                </Typography>
                <CodeBlock code={gitConfigTokenCommand(created.token)} copyLabel="Copy git config command" />
              </Box>
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button variant="contained" onClick={handleClose}>
              I’ve copied it
            </Button>
          </DialogActions>
        </>
      ) : (
        <Box component="form" onSubmit={onSubmit} noValidate>
          <DialogTitle id={titleId}>Create an API token</DialogTitle>
          <DialogContent>
            <Typography color="text.secondary" sx={{ mb: 2 }}>
              The hook uses this token to send scans. Create one per machine so you can revoke them separately.
            </Typography>
            {create.error ? (
              <Alert severity="error" sx={{ mb: 2 }}>
                {errorMessage(create.error)}
              </Alert>
            ) : null}
            <TextField
              label="Name"
              placeholder="e.g. Work laptop"
              value={name}
              onChange={(e) => setName(e.target.value)}
              slotProps={{ htmlInput: { maxLength: 100 } }}
              autoFocus
              required
              sx={{ mt: 1 }}
            />
          </DialogContent>
          <DialogActions>
            <Button onClick={handleClose} disabled={create.isPending}>
              Cancel
            </Button>
            <Button
              type="submit"
              variant="contained"
              disabled={create.isPending || !name.trim()}
              startIcon={create.isPending ? <CircularProgress size={16} color="inherit" /> : null}
            >
              Create token
            </Button>
          </DialogActions>
        </Box>
      )}
    </Dialog>
  );
}

export function TokensSection() {
  const tokens = useTokens();
  const remove = useDeleteToken();
  const notify = useNotify();
  const [createOpen, setCreateOpen] = useState(false);
  const [toDelete, setToDelete] = useState<ApiToken | null>(null);

  return (
    <SettingsSection
      id="tokens"
      title="API tokens"
      icon={<KeyOutlinedIcon />}
      description="The pre-push hook authenticates with a token from git config (kasper.token)."
      disablePadding
      action={
        <Button variant="contained" startIcon={<AddIcon />} onClick={() => setCreateOpen(true)}>
          Create token
        </Button>
      }
    >
      {tokens.isPending ? (
        <TableSkeleton rows={3} columns={3} label="Loading tokens" bare />
      ) : tokens.isError ? (
        <Box sx={{ p: 2 }}>
          <QueryError error={tokens.error} what="tokens" onRetry={() => void tokens.refetch()} />
        </Box>
      ) : tokens.data.length === 0 ? (
        <EmptyState
          variant="plain"
          icon={<KeyOutlinedIcon />}
          title="No tokens yet"
          titleComponent="h3"
          description="Create one to connect the hook. Use one token per machine so you can revoke them separately."
        />
      ) : (
        <TableContainer sx={{ position: 'relative' }}>
          <Table aria-label="API tokens">
            <TableHead>
              <TableRow>
                <TableCell sx={{ pl: { xs: 2, sm: 2.5 } }}>Name</TableCell>
                <TableCell sx={{ display: { xs: 'none', sm: 'table-cell' } }}>Created</TableCell>
                <TableCell>Last used</TableCell>
                <TableCell align="right" sx={{ pr: { xs: 1, sm: 1.5 } }}>
                  <Box component="span" sx={visuallyHidden}>
                    Actions
                  </Box>
                </TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {tokens.data.map((t) => (
                <TableRow key={t.id} hover>
                  <TableCell sx={{ pl: { xs: 2, sm: 2.5 } }}>
                    <Stack direction="row" spacing={1.5} sx={{ alignItems: 'center', minWidth: 0 }}>
                      <Box
                        aria-hidden
                        sx={{
                          display: { xs: 'none', sm: 'inline-grid' },
                          placeItems: 'center',
                          width: 32,
                          height: 32,
                          flexShrink: 0,
                          borderRadius: 2,
                          bgcolor: 'background.subtle',
                          border: 1,
                          borderColor: 'divider',
                          color: 'text.secondary',
                          '& svg': { fontSize: 18 },
                        }}
                      >
                        <KeyOutlinedIcon />
                      </Box>
                      <Typography variant="body2" component="span" sx={{ fontWeight: 650, wordBreak: 'break-word' }}>
                        {t.name}
                      </Typography>
                    </Stack>
                  </TableCell>
                  <TableCell sx={{ display: { xs: 'none', sm: 'table-cell' }, color: 'text.secondary', whiteSpace: 'nowrap' }}>
                    {formatDate(t.createdAt)}
                  </TableCell>
                  <TableCell title={formatDateTime(t.lastUsedAt, '')} sx={{ whiteSpace: 'nowrap' }}>
                    {t.lastUsedAt ? (
                      formatRelative(t.lastUsedAt, 'Never')
                    ) : (
                      <Typography variant="body2" component="span" color="text.secondary" sx={{ fontStyle: 'italic' }}>
                        Never
                      </Typography>
                    )}
                  </TableCell>
                  <TableCell align="right" sx={{ pr: { xs: 1, sm: 1.5 } }}>
                    <Tooltip title={`Delete ${t.name}`}>
                      <IconButton aria-label={`Delete token ${t.name}`} onClick={() => setToDelete(t)} sx={{ '&:hover': { color: 'error.main' } }}>
                        <DeleteOutlineIcon />
                      </IconButton>
                    </Tooltip>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      <CreateTokenDialog open={createOpen} onClose={() => setCreateOpen(false)} />

      <ConfirmDialog
        open={toDelete !== null}
        title={`Delete token “${toDelete?.name ?? ''}”?`}
        confirmLabel="Delete token"
        pending={remove.isPending}
        error={remove.error ? errorMessage(remove.error) : null}
        onClose={() => {
          setToDelete(null);
          remove.reset();
        }}
        onConfirm={() => {
          if (!toDelete) return;
          remove.mutate(toDelete.id, {
            onSuccess: () => {
              notify(`Deleted token ${toDelete.name}.`);
              setToDelete(null);
            },
          });
        }}
      >
        Pushes from machines using this token will be blocked until they’re configured with a new one.
      </ConfirmDialog>
    </SettingsSection>
  );
}
