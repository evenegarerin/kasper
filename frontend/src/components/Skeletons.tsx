import Box from '@mui/material/Box';
import Paper from '@mui/material/Paper';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';

export interface TableSkeletonProps {
  rows?: number;
  columns?: number;
  /** Accessible name for the loading region, e.g. "Loading repositories". */
  label: string;
  /** Render without the outlined surface (when already inside a SectionCard). */
  bare?: boolean;
}

/** Placeholder matching a table's header + rows, so content doesn't jump when it loads. */
export function TableSkeleton({ rows = 5, columns = 4, label, bare = false }: TableSkeletonProps) {
  const widths = ['38%', '18%', '12%', '16%', '14%', '10%'];
  const body = (
    <Box role="status" aria-label={label} aria-busy="true">
      <Stack direction="row" spacing={3} sx={{ px: 2, py: 1.5, bgcolor: 'background.subtle', borderBottom: 1, borderColor: 'divider' }}>
        {Array.from({ length: columns }, (_v, c) => (
          <Skeleton key={c} variant="text" sx={{ width: widths[c % widths.length], fontSize: 13 }} />
        ))}
      </Stack>
      {Array.from({ length: rows }, (_v, r) => (
        <Stack
          key={r}
          direction="row"
          spacing={3}
          sx={{ px: 2, py: 2, alignItems: 'center', borderBottom: r === rows - 1 ? 0 : 1, borderColor: 'divider' }}
        >
          {Array.from({ length: columns }, (_w, c) => (
            <Skeleton key={c} variant="text" sx={{ width: widths[c % widths.length], fontSize: c === 0 ? 16 : 14 }} />
          ))}
        </Stack>
      ))}
    </Box>
  );
  if (bare) return body;
  return (
    <Paper variant="outlined" sx={{ overflow: 'hidden' }}>
      {body}
    </Paper>
  );
}

export interface CardsSkeletonProps {
  count?: number;
  /** stat = StatCard shape (default), section = taller SectionCard shape. */
  variant?: 'stat' | 'section';
  label: string;
}

/** Placeholder row of StatCards or SectionCards, laid out in the same responsive grid. */
export function CardsSkeleton({ count = 3, variant = 'stat', label }: CardsSkeletonProps) {
  return (
    <Box
      role="status"
      aria-label={label}
      aria-busy="true"
      sx={{
        display: 'grid',
        gap: 2,
        gridTemplateColumns: variant === 'stat' ? 'repeat(auto-fill, minmax(min(100%, 220px), 1fr))' : '1fr',
      }}
    >
      {Array.from({ length: count }, (_v, i) => (
        <Paper key={i} variant="outlined" sx={{ p: 2.25 }}>
          <Skeleton variant="text" width={variant === 'stat' ? '50%' : '30%'} sx={{ fontSize: 14 }} />
          {variant === 'stat' ? (
            <>
              <Skeleton variant="text" width="35%" sx={{ fontSize: '2rem' }} />
              <Skeleton variant="text" width="60%" sx={{ fontSize: 13 }} />
            </>
          ) : (
            <Stack spacing={1} sx={{ mt: 2 }}>
              <Skeleton variant="rounded" height={36} />
              <Skeleton variant="rounded" height={36} />
              <Skeleton variant="rounded" height={36} width="70%" />
            </Stack>
          )}
        </Paper>
      ))}
    </Box>
  );
}
