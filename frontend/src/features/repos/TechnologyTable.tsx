import { useState } from 'react';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import FormControl from '@mui/material/FormControl';
import FormControlLabel from '@mui/material/FormControlLabel';
import InputAdornment from '@mui/material/InputAdornment';
import InputLabel from '@mui/material/InputLabel';
import Link from '@mui/material/Link';
import MenuItem from '@mui/material/MenuItem';
import Select from '@mui/material/Select';
import Stack from '@mui/material/Stack';
import Switch from '@mui/material/Switch';
import Table from '@mui/material/Table';
import TableBody from '@mui/material/TableBody';
import TableCell from '@mui/material/TableCell';
import TableContainer from '@mui/material/TableContainer';
import TableHead from '@mui/material/TableHead';
import TablePagination from '@mui/material/TablePagination';
import TableRow from '@mui/material/TableRow';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import Inventory2OutlinedIcon from '@mui/icons-material/Inventory2Outlined';
import SearchIcon from '@mui/icons-material/Search';
import SearchOffIcon from '@mui/icons-material/SearchOff';
import type { TechnologyNode } from '../../api/types';
import { BreakableText } from '../../components/BreakableText';
import { EcosystemBadge } from '../../components/EcosystemBadge';
import { EmptyState } from '../../components/EmptyState';
import { IconTile } from '../../components/IconTile';
import { KindIcon } from '../../components/KindIcon';
import { fonts } from '../../theme/theme';
import { TechnologyStatus } from './StatusCell';
import { filterTechnologies, hasFindings, kindLabel, type TableFilters } from './technology';
import { useTranslation } from 'react-i18next';

interface TechnologyTableProps {
  nodes: readonly TechnologyNode[];
  filters: TableFilters;
  onFiltersChange: (next: Partial<TableFilters>) => void;
  onSelect: (nodeId: number) => void;
}

const ROWS_PER_PAGE = [25, 50, 100];

/** Hidden on phones; the version moves under the name there. */
const hideXs = { display: { xs: 'none', sm: 'table-cell' } } as const;
const hideBelowMd = { display: { xs: 'none', md: 'table-cell' } } as const;

function DependencyType({ direct }: { direct: boolean }) {
  const { t } = useTranslation();
  return direct ? (
    <Box
      component="span"
      sx={{ fontSize: 12, fontWeight: 650, px: 0.75, lineHeight: '20px', borderRadius: 1, border: 1, borderColor: 'dividerStrong', whiteSpace: 'nowrap' }}
    >
      {t('repos.table.direct')}
    </Box>
  ) : (
    <Typography variant="body2" component="span" color="text.secondary">
      {t('repos.table.transitive')}
    </Typography>
  );
}

export function TechnologyTable({ nodes, filters, onFiltersChange, onSelect }: TechnologyTableProps) {
  const { t } = useTranslation();
  const [page, setPage] = useState(0);
  const [rowsPerPage, setRowsPerPage] = useState(ROWS_PER_PAGE[0]);

  const kinds = [...new Set(nodes.map((n) => n.kind))].sort();
  const rows = filterTechnologies(nodes, filters);
  const lastPage = Math.max(0, Math.ceil(rows.length / rowsPerPage) - 1);
  const currentPage = Math.min(page, lastPage);
  const visible = rows.slice(currentPage * rowsPerPage, currentPage * rowsPerPage + rowsPerPage);

  const update = (next: Partial<TableFilters>) => {
    setPage(0);
    onFiltersChange(next);
  };

  const filtered = filters.kind !== '' || filters.onlyFindings || filters.query !== '';

  return (
    <Box>
      <Stack
        direction={{ xs: 'column', md: 'row' }}
        spacing={{ xs: 1.5, md: 2 }}
        sx={{ alignItems: { md: 'center' }, px: { xs: 2, sm: 2.5 }, py: 2, borderBottom: 1, borderColor: 'divider' }}
      >
        <TextField
          label={t('repos.table.search')}
          placeholder={t('repos.table.searchPlaceholder')}
          size="small"
          type="search"
          value={filters.query}
          onChange={(e) => update({ query: e.target.value })}
          sx={{ maxWidth: { md: 340 } }}
          slotProps={{
            input: {
              startAdornment: (
                <InputAdornment position="start">
                  <SearchIcon fontSize="small" />
                </InputAdornment>
              ),
            },
          }}
        />
        <Stack direction="row" useFlexGap sx={{ alignItems: 'center', flexWrap: 'wrap', columnGap: 2, rowGap: 1 }}>
          <FormControl size="small" sx={{ minWidth: 170, flex: { xs: '1 1 170px', md: '0 0 auto' } }}>
            <InputLabel id="kind-filter-label" shrink>
              {t('repos.table.kind')}
            </InputLabel>
            <Select
              labelId="kind-filter-label"
              label={t('repos.table.kind')}
              notched
              displayEmpty
              value={filters.kind}
              onChange={(e) => update({ kind: e.target.value })}
            >
              <MenuItem value="">{t('repos.table.allKinds')}</MenuItem>
              {kinds.map((kind) => (
                <MenuItem key={kind} value={kind}>
                  <KindIcon kind={kind} sx={{ fontSize: 18, color: 'text.secondary', mr: 0.5 }} />
                  {kindLabel(kind)}
                </MenuItem>
              ))}
            </Select>
          </FormControl>
          <FormControlLabel
            control={<Switch checked={filters.onlyFindings} onChange={(e) => update({ onlyFindings: e.target.checked })} />}
            label={t('repos.table.onlyFindings')}
            sx={{ mr: 0, flexShrink: 0, '& .MuiFormControlLabel-label': { whiteSpace: 'nowrap' } }}
          />
        </Stack>
        <Typography variant="body2" color="text.secondary" sx={{ ml: { md: 'auto' }, whiteSpace: 'nowrap' }} role="status">
          {rows.length === nodes.length
            ? t('repos.table.count', { count: nodes.length })
            : t('repos.table.countFiltered', { shown: rows.length, count: nodes.length })}
        </Typography>
      </Stack>

      <TableContainer sx={{ position: 'relative' }}>
        <Table aria-label={t('repos.table.label')} sx={{ tableLayout: { xs: 'fixed', sm: 'auto' } }}>
          <TableHead>
            <TableRow>
              <TableCell sx={{ pl: { xs: 2, sm: 2.5 } }}>{t('repos.table.technology')}</TableCell>
              <TableCell sx={hideXs}>{t('repos.table.version')}</TableCell>
              <TableCell sx={hideBelowMd}>{t('repos.table.dependency')}</TableCell>
              <TableCell sx={{ width: { xs: 120, sm: 'auto' }, pl: { xs: 1, sm: 2 }, pr: { xs: 2, sm: 2.5 } }}>{t('repos.table.status')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {visible.length === 0 ? (
              <TableRow>
                <TableCell colSpan={4} sx={{ p: 0 }}>
                  <EmptyState
                    variant="plain"
                    align="center"
                    icon={filtered ? <SearchOffIcon /> : <Inventory2OutlinedIcon />}
                    title={filtered ? t('repos.table.noMatchTitle') : t('repos.table.emptyTitle')}
                    description={filtered ? t('repos.table.noMatchBody') : t('repos.table.emptyBody')}
                    actions={
                      filtered ? (
                        <Button variant="outlined" onClick={() => update({ kind: '', onlyFindings: false, query: '' })}>
                          {t('repos.table.clearFilters')}
                        </Button>
                      ) : undefined
                    }
                  />
                </TableCell>
              </TableRow>
            ) : (
              visible.map((node) => {
                const flagged = hasFindings(node);
                return (
                  <TableRow key={node.id} hover>
                    <TableCell sx={{ pl: { xs: 2, sm: 2.5 }, py: 1.5 }}>
                      <Stack direction="row" spacing={1.5} sx={{ alignItems: 'center', minWidth: 0 }}>
                        <IconTile size={32} iconSize={18} decorative={false} sx={{ display: { xs: 'none', sm: 'inline-grid' } }}>
                          <KindIcon kind={node.kind} labelled />
                        </IconTile>
                        <Box sx={{ minWidth: 0 }}>
                          <Link
                            component="button"
                            type="button"
                            onClick={() => onSelect(node.id)}
                            color={flagged ? 'text.primary' : 'inherit'}
                            underline="hover"
                            sx={{ fontWeight: flagged ? 650 : 560, textAlign: 'left', fontSize: 14.5, overflowWrap: 'break-word', display: 'block' }}
                          >
                            <BreakableText text={node.name} />
                          </Link>
                          <Stack direction="row" useFlexGap sx={{ mt: 0.5, gap: 1, alignItems: 'center', flexWrap: 'wrap', minWidth: 0 }}>
                            <Box sx={{ display: { xs: 'inline-flex', sm: 'none' }, color: 'text.secondary', '& svg': { fontSize: 16 } }}>
                              <KindIcon kind={node.kind} labelled />
                            </Box>
                            <EcosystemBadge ecosystem={node.ecosystem} />
                            <Box
                              component="span"
                              sx={{ display: { xs: 'inline', sm: 'none' }, fontFamily: fonts.mono, fontSize: 12.5, color: 'text.secondary', wordBreak: 'break-all' }}
                            >
                              {node.version}
                            </Box>
                          </Stack>
                        </Box>
                      </Stack>
                    </TableCell>
                    <TableCell sx={{ ...hideXs, fontFamily: fonts.mono, fontSize: 13, whiteSpace: 'nowrap' }}>{node.version}</TableCell>
                    <TableCell sx={hideBelowMd}>
                      <DependencyType direct={node.direct} />
                    </TableCell>
                    <TableCell sx={{ pl: { xs: 1, sm: 2 }, pr: { xs: 2, sm: 2.5 }, '& .MuiTypography-root': { whiteSpace: 'nowrap' } }}>
                      <TechnologyStatus node={node} />
                    </TableCell>
                  </TableRow>
                );
              })
            )}
          </TableBody>
        </Table>
      </TableContainer>
      {rows.length > ROWS_PER_PAGE[0] ? (
        <TablePagination
          component="div"
          count={rows.length}
          page={currentPage}
          onPageChange={(_e, p) => setPage(p)}
          rowsPerPage={rowsPerPage}
          rowsPerPageOptions={ROWS_PER_PAGE}
          onRowsPerPageChange={(e) => {
            setRowsPerPage(Number(e.target.value));
            setPage(0);
          }}
          sx={{ borderTop: 1, borderColor: 'divider' }}
        />
      ) : null}
    </Box>
  );
}
