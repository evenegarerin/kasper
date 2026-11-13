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
import { IconTile } from '../../components/IconTile';
import { useNotify } from '../../components/notifyContext';
import { QueryError } from '../../components/QueryState';
import { TableSkeleton } from '../../components/Skeletons';
import { gitConfigTokenCommand } from '../../config';
import { fonts } from '../../theme/theme';
import { SettingsSection } from './SettingsSection';
import { SettingTarget } from './SettingTarget';
import { visuallyHidden } from '../../components/a11y';
import { useTranslation } from 'react-i18next';

export function CreateTokenDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const { t } = useTranslation();
  const titleId = useId();
  const [name, setName] = useState('');
  const [created, setCreated] = useState<CreatedApiToken | null>(null);
  const create = useCreateToken();

  const handleClose = () => {
    if (create.isPending) return;
    onClose();
  };

  const resetDialog = () => {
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
      slotProps={{ transition: { onExited: resetDialog } }}
      aria-labelledby={titleId}
    >
      {created ? (
        <>
          <DialogTitle id={titleId}>{t('settings.tokens.dialog.createdTitle', { name: created.name })}</DialogTitle>
          <DialogContent>
            <Stack spacing={2.5}>
              <Alert severity="warning">{t('settings.tokens.dialog.copyNow')}</Alert>
              <Box component="section" aria-labelledby={`${titleId}-token`}>
                <Box sx={{ border: 1, borderColor: 'dividerStrong', borderRadius: 2.5, overflow: 'hidden', boxShadow: 1 }}>
                  <Stack
                    direction="row"
                    sx={{ alignItems: 'center', justifyContent: 'space-between', gap: 1, pl: 2, pr: 1, py: 0.75, bgcolor: 'background.subtle', borderBottom: 1, borderColor: 'divider' }}
                  >
                    <Stack direction="row" spacing={1} sx={{ alignItems: 'center', minWidth: 0 }}>
                      <KeyOutlinedIcon aria-hidden sx={{ fontSize: 18, color: 'text.secondary' }} />
                      <Typography id={`${titleId}-token`} variant="subtitle2" component="h3">
                        {t('settings.tokens.dialog.token')}
                      </Typography>
                    </Stack>
                    <CopyButton text={created.token} label={t('settings.tokens.dialog.copyToken')} variant="button" />
                  </Stack>
                  <Box
                    component="code"
                    aria-label={t('settings.tokens.dialog.newToken')}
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
                  {t('settings.tokens.dialog.configureGit')}
                </Typography>
                <CodeBlock code={gitConfigTokenCommand(created.token)} copyLabel={t('settings.tokens.dialog.copyGit')} />
              </Box>
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button variant="contained" onClick={handleClose}>
              {t('settings.tokens.dialog.done')}
            </Button>
          </DialogActions>
        </>
      ) : (
        <Box component="form" onSubmit={onSubmit} noValidate>
          <DialogTitle id={titleId}>{t('settings.tokens.dialog.title')}</DialogTitle>
          <DialogContent>
            <Typography color="text.secondary" sx={{ mb: 2 }}>
              {t('settings.tokens.dialog.intro')}
            </Typography>
            {create.error ? (
              <Alert severity="error" sx={{ mb: 2 }}>
                {errorMessage(create.error)}
              </Alert>
            ) : null}
            <TextField
              label={t('settings.tokens.dialog.name')}
              placeholder={t('settings.tokens.dialog.namePlaceholder')}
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
              {t('common.actions.cancel')}
            </Button>
            <Button
              type="submit"
              variant="contained"
              disabled={create.isPending || !name.trim()}
              startIcon={create.isPending ? <CircularProgress size={16} color="inherit" /> : null}
            >
              {t('settings.tokens.dialog.submit')}
            </Button>
          </DialogActions>
        </Box>
      )}
    </Dialog>
  );
}

export function TokensSection() {
  const { t } = useTranslation();
  const tokens = useTokens();
  const remove = useDeleteToken();
  const notify = useNotify();
  const [createOpen, setCreateOpen] = useState(false);
  const [toDelete, setToDelete] = useState<ApiToken | null>(null);

  return (
    <SettingsSection
      id="tokens"
      title={t('settings.sections.tokens')}
      icon={<KeyOutlinedIcon />}
      description={t('settings.tokens.description', { key: 'kasper.token' })}
      disablePadding
      action={
        <SettingTarget id="tokens-create" sx={{ display: 'inline-flex' }}>
          <Button variant="contained" startIcon={<AddIcon />} onClick={() => setCreateOpen(true)}>
            {t('settings.tokens.create')}
          </Button>
        </SettingTarget>
      }
    >
      <SettingTarget id="tokens-list" inset>
        {tokens.isPending ? (
          <TableSkeleton rows={3} columns={3} label={t('settings.tokens.loading')} bare />
        ) : tokens.isError ? (
          <Box sx={{ p: 2 }}>
            <QueryError error={tokens.error} what={t('settings.tokens.what')} onRetry={() => void tokens.refetch()} />
          </Box>
        ) : tokens.data.length === 0 ? (
          <EmptyState
            variant="plain"
            icon={<KeyOutlinedIcon />}
            title={t('settings.tokens.emptyTitle')}
            titleComponent="h3"
            description={t('settings.tokens.emptyBody')}
          />
        ) : (
          <TableContainer sx={{ position: 'relative' }}>
            <Table aria-label={t('settings.tokens.tableLabel')}>
              <TableHead>
                <TableRow>
                  <TableCell sx={{ pl: { xs: 2, sm: 2.5 } }}>{t('settings.tokens.name')}</TableCell>
                  <TableCell sx={{ display: { xs: 'none', sm: 'table-cell' } }}>{t('settings.tokens.created')}</TableCell>
                  <TableCell>{t('settings.tokens.lastUsed')}</TableCell>
                  <TableCell align="right" sx={{ pr: { xs: 1, sm: 1.5 } }}>
                    <Box component="span" sx={visuallyHidden}>
                      {t('settings.tokens.actions')}
                    </Box>
                  </TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {tokens.data.map((token) => (
                  <TableRow key={token.id} hover>
                    <TableCell sx={{ pl: { xs: 2, sm: 2.5 } }}>
                      <Stack direction="row" spacing={1.5} sx={{ alignItems: 'center', minWidth: 0 }}>
                        <IconTile size={32} iconSize={18} sx={{ display: { xs: 'none', sm: 'inline-grid' } }}>
                          <KeyOutlinedIcon />
                        </IconTile>
                        <Typography variant="body2" component="span" sx={{ fontWeight: 650, wordBreak: 'break-word' }}>
                          {token.name}
                        </Typography>
                      </Stack>
                    </TableCell>
                    <TableCell sx={{ display: { xs: 'none', sm: 'table-cell' }, color: 'text.secondary', whiteSpace: 'nowrap' }}>
                      {formatDate(token.createdAt)}
                    </TableCell>
                    <TableCell title={formatDateTime(token.lastUsedAt, '')} sx={{ whiteSpace: 'nowrap' }}>
                      {token.lastUsedAt ? (
                        formatRelative(token.lastUsedAt, t('common.time.never'))
                      ) : (
                        <Typography variant="body2" component="span" color="text.secondary" sx={{ fontStyle: 'italic' }}>
                          {t('common.time.never')}
                        </Typography>
                      )}
                    </TableCell>
                    <TableCell align="right" sx={{ pr: { xs: 1, sm: 1.5 } }}>
                      <Tooltip title={t('settings.tokens.deleteTooltip', { name: token.name })}>
                        <IconButton aria-label={t('settings.tokens.deleteLabel', { name: token.name })} onClick={() => setToDelete(token)} sx={{ '&:hover': { color: 'error.main' } }}>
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
      </SettingTarget>

      <CreateTokenDialog open={createOpen} onClose={() => setCreateOpen(false)} />

      <ConfirmDialog
        open={toDelete !== null}
        title={t('settings.tokens.deleteTitle', { name: toDelete?.name ?? '' })}
        confirmLabel={t('settings.tokens.deleteConfirm')}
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
              notify(t('settings.tokens.deleted', { name: toDelete.name }));
              setToDelete(null);
            },
          });
        }}
      >
        {t('settings.tokens.deleteBody')}
      </ConfirmDialog>
    </SettingsSection>
  );
}
