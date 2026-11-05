import { useId, type ReactNode } from 'react';
import Box from '@mui/material/Box';
import Divider from '@mui/material/Divider';
import Drawer from '@mui/material/Drawer';
import IconButton from '@mui/material/IconButton';
import Link from '@mui/material/Link';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import CloseIcon from '@mui/icons-material/Close';
import OpenInNewIcon from '@mui/icons-material/OpenInNew';
import type { TechnologyGraph, TechnologyNode } from '../../api/types';
import { CopyButton } from '../../components/CopyButton';
import { EolChip, SeverityChip } from '../../components/Findings';
import { formatDate } from '../../components/format';
import { fonts } from '../../theme/theme';
import { kindLabel, severityRank } from './technology';

interface NodeDetailsDrawerProps {
  graph: TechnologyGraph | undefined;
  nodeId: number | null;
  onClose: () => void;
  onSelect: (nodeId: number) => void;
}

function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <Box sx={{ display: 'grid', gridTemplateColumns: '110px 1fr', gap: 1, py: 0.5 }}>
      <Typography component="dt" variant="body2" color="text.secondary">
        {label}
      </Typography>
      <Typography component="dd" variant="body2" sx={{ m: 0, minWidth: 0, wordBreak: 'break-word' }}>
        {children}
      </Typography>
    </Box>
  );
}

function RelatedList({ title, nodes, onSelect }: { title: string; nodes: TechnologyNode[]; onSelect: (id: number) => void }) {
  if (nodes.length === 0) return null;
  return (
    <Box>
      <Typography variant="subtitle2" component="h3" sx={{ mb: 0.5 }}>
        {title}
      </Typography>
      <Stack component="ul" spacing={0.25} sx={{ listStyle: 'none', p: 0, m: 0 }}>
        {nodes.map((n) => (
          <li key={n.id}>
            <Link component="button" type="button" variant="body2" onClick={() => onSelect(n.id)} sx={{ textAlign: 'left' }}>
              {n.name} <Box component="span" sx={{ fontFamily: fonts.mono, color: 'text.secondary' }}>{n.version}</Box>
            </Link>
          </li>
        ))}
      </Stack>
    </Box>
  );
}

function Details({ node, graph, onClose, onSelect, titleId }: { node: TechnologyNode; graph: TechnologyGraph; onClose: () => void; onSelect: (id: number) => void; titleId: string }) {
  const byId = new Map(graph.nodes.map((n) => [n.id, n]));
  const parents = graph.edges.filter((e) => e.child === node.id && e.parent !== node.id).map((e) => byId.get(e.parent)).filter((n): n is TechnologyNode => n !== undefined);
  const children = graph.edges.filter((e) => e.parent === node.id && e.child !== node.id).map((e) => byId.get(e.child)).filter((n): n is TechnologyNode => n !== undefined);
  const advisories = [...node.advisories].sort((a, b) => severityRank(b.severity) - severityRank(a.severity));

  return (
    <Stack spacing={3} sx={{ p: 3 }}>
      <Stack direction="row" spacing={1} sx={{ alignItems: 'flex-start' }}>
        <Box sx={{ flexGrow: 1, minWidth: 0 }}>
          <Typography variant="overline" color="text.secondary">
            {kindLabel(node.kind)} · {node.ecosystem}
          </Typography>
          <Typography id={titleId} variant="h5" component="h2" sx={{ wordBreak: 'break-word' }}>
            {node.name}
          </Typography>
          <Typography sx={{ fontFamily: fonts.mono, fontSize: 14, color: 'text.secondary' }}>{node.version}</Typography>
        </Box>
        <IconButton aria-label="Close details" onClick={onClose}>
          <CloseIcon />
        </IconButton>
      </Stack>

      <Box component="dl" sx={{ m: 0 }}>
        <Field label="Dependency">{node.direct ? 'Direct' : 'Transitive'}</Field>
        {node.purl ? (
          <Field label="Package URL">
            <Box component="span" sx={{ display: 'inline-flex', alignItems: 'center', gap: 0.5 }}>
              <Box component="code" sx={{ fontFamily: fonts.mono, fontSize: 12.5, wordBreak: 'break-all' }}>
                {node.purl}
              </Box>
              <CopyButton text={node.purl} label="Copy package URL" />
            </Box>
          </Field>
        ) : null}
      </Box>

      <Divider />

      <Box component="section" aria-labelledby={`${titleId}-adv`}>
        <Typography id={`${titleId}-adv`} variant="h6" component="h3" sx={{ mb: 1.5 }}>
          Advisories
        </Typography>
        {advisories.length === 0 ? (
          <Typography variant="body2" color="text.secondary">
            No known advisories for this version.
          </Typography>
        ) : (
          <Stack component="ul" spacing={2} sx={{ listStyle: 'none', p: 0, m: 0 }}>
            {advisories.map((a) => (
              <Box component="li" key={a.id} sx={{ border: 1, borderColor: 'divider', borderRadius: 1.5, p: 2 }}>
                <Stack direction="row" spacing={1} useFlexGap sx={{ alignItems: 'center', flexWrap: 'wrap', mb: 1 }}>
                  <SeverityChip severity={a.severity} />
                  {a.url ? (
                    <Link href={a.url} target="_blank" rel="noopener noreferrer" sx={{ fontFamily: fonts.mono, fontSize: 13, display: 'inline-flex', alignItems: 'center', gap: 0.5 }}>
                      {a.id}
                      <OpenInNewIcon sx={{ fontSize: 14 }} aria-label="(opens in a new tab)" />
                    </Link>
                  ) : (
                    <Typography component="span" sx={{ fontFamily: fonts.mono, fontSize: 13 }}>
                      {a.id}
                    </Typography>
                  )}
                  <Typography component="span" variant="caption" color="text.secondary">
                    {a.source}
                  </Typography>
                </Stack>
                <Typography variant="body2">{a.summary}</Typography>
              </Box>
            ))}
          </Stack>
        )}
      </Box>

      <Box component="section" aria-labelledby={`${titleId}-eol`}>
        <Typography id={`${titleId}-eol`} variant="h6" component="h3" sx={{ mb: 1.5 }}>
          End of life
        </Typography>
        {node.eol ? (
          <Stack spacing={1}>
            {node.eol.isEol ? <EolChip label={`End of life${node.eol.eolDate ? ` since ${formatDate(node.eol.eolDate)}` : ''}`} /> : null}
            <Box component="dl" sx={{ m: 0 }}>
              <Field label="Product">{node.eol.product}</Field>
              <Field label="Release cycle">{node.eol.cycle}</Field>
              <Field label={node.eol.isEol ? 'Ended' : 'Supported until'}>{formatDate(node.eol.eolDate, 'No date announced')}</Field>
            </Box>
          </Stack>
        ) : (
          <Typography variant="body2" color="text.secondary">
            No lifecycle data for this technology.
          </Typography>
        )}
      </Box>

      <Divider />
      <RelatedList title="Required by" nodes={parents} onSelect={onSelect} />
      <RelatedList title="Depends on" nodes={children} onSelect={onSelect} />
    </Stack>
  );
}

export function NodeDetailsDrawer({ graph, nodeId, onClose, onSelect }: NodeDetailsDrawerProps) {
  const titleId = useId();
  const node = nodeId === null ? undefined : graph?.nodes.find((n) => n.id === nodeId);
  return (
    <Drawer
      anchor="right"
      open={node !== undefined}
      onClose={onClose}
      slotProps={{
        paper: { sx: { width: { xs: '100%', sm: 480 } }, role: 'dialog', 'aria-modal': true, 'aria-labelledby': titleId },
      }}
    >
      {node && graph ? <Details node={node} graph={graph} onClose={onClose} onSelect={onSelect} titleId={titleId} /> : null}
    </Drawer>
  );
}
