import { useState } from 'react';
import FormControl from '@mui/material/FormControl';
import FormControlLabel from '@mui/material/FormControlLabel';
import InputAdornment from '@mui/material/InputAdornment';
import InputLabel from '@mui/material/InputLabel';
import Link from '@mui/material/Link';
import MenuItem from '@mui/material/MenuItem';
import Paper from '@mui/material/Paper';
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
import Button from '@mui/material/Button';
import SearchIcon from '@mui/icons-material/Search';
import type { TechnologyNode } from '../../api/types';
import { fonts } from '../../theme/theme';
import { TechnologyStatus } from './StatusCell';
import { filterTechnologies, kindLabel, type TableFilters } from './technology';

interface TechnologyTableProps {
  nodes: readonly TechnologyNode[];
  filters: TableFilters;
  onFiltersChange: (next: Partial<TableFilters>) => void;
  onSelect: (nodeId: number) => void;
}

const ROWS_PER_PAGE = [25, 50, 100];

export function TechnologyTable({ nodes, filters, onFiltersChange, onSelect }: TechnologyTableProps) {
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
    <Stack spacing={2}>
      <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} sx={{ alignItems: { md: 'center' } }}>
        <TextField
          label="Search"
          placeholder="Name, version, ecosystem or purl"
          size="small"
          type="search"
          value={filters.query}
          onChange={(e) => update({ query: e.target.value })}
          sx={{ maxWidth: { md: 360 } }}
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
        <FormControl size="small" sx={{ minWidth: 180 }}>
          <InputLabel id="kind-filter-label">Kind</InputLabel>
          <Select
            labelId="kind-filter-label"
            label="Kind"
            value={filters.kind}
            onChange={(e) => update({ kind: e.target.value })}
          >
            <MenuItem value="">All kinds</MenuItem>
            {kinds.map((kind) => (
              <MenuItem key={kind} value={kind}>
                {kindLabel(kind)}
              </MenuItem>
            ))}
          </Select>
        </FormControl>
        <FormControlLabel
          control={<Switch checked={filters.onlyFindings} onChange={(e) => update({ onlyFindings: e.target.checked })} />}
          label="Only with findings"
        />
        <Typography variant="body2" color="text.secondary" sx={{ ml: { md: 'auto' } }} role="status">
          {rows.length === nodes.length ? `${nodes.length} technologies` : `${rows.length} of ${nodes.length} technologies`}
        </Typography>
      </Stack>

      <TableContainer component={Paper} variant="outlined">
        <Table size="small" aria-label="Technologies">
          <TableHead>
            <TableRow>
              <TableCell>Kind</TableCell>
              <TableCell>Ecosystem</TableCell>
              <TableCell>Name</TableCell>
              <TableCell>Version</TableCell>
              <TableCell>Dependency</TableCell>
              <TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {visible.length === 0 ? (
              <TableRow>
                <TableCell colSpan={6} sx={{ py: 6, textAlign: 'center' }}>
                  <Typography sx={{ mb: filtered ? 1 : 0 }}>
                    {filtered ? 'No technologies match these filters.' : 'This branch has no technologies recorded.'}
                  </Typography>
                  {filtered ? (
                    <Button onClick={() => update({ kind: '', onlyFindings: false, query: '' })}>Clear filters</Button>
                  ) : null}
                </TableCell>
              </TableRow>
            ) : (
              visible.map((node) => (
                <TableRow key={node.id} hover>
                  <TableCell sx={{ whiteSpace: 'nowrap' }}>{kindLabel(node.kind)}</TableCell>
                  <TableCell>{node.ecosystem}</TableCell>
                  <TableCell sx={{ maxWidth: 360, wordBreak: 'break-word' }}>
                    <Link
                      component="button"
                      type="button"
                      onClick={() => onSelect(node.id)}
                      sx={{ fontWeight: 600, textAlign: 'left', fontSize: 14 }}
                    >
                      {node.name}
                    </Link>
                  </TableCell>
                  <TableCell sx={{ fontFamily: fonts.mono, fontSize: 13 }}>{node.version}</TableCell>
                  <TableCell>{node.direct ? 'Direct' : 'Transitive'}</TableCell>
                  <TableCell>
                    <TechnologyStatus node={node} />
                  </TableCell>
                </TableRow>
              ))
            )}
          </TableBody>
        </Table>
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
          />
        ) : null}
      </TableContainer>
    </Stack>
  );
}
