import { useMemo, useState } from 'react';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Paper from '@mui/material/Paper';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import { SimpleTreeView } from '@mui/x-tree-view/SimpleTreeView';
import { TreeItem } from '@mui/x-tree-view/TreeItem';
import type { TechnologyGraph, TechnologyNode } from '../../api/types';
import { fonts } from '../../theme/theme';
import { buildDependencyTree, collectKeys, type DependencyTreeItem } from './dependencyTree';
import { highestSeverity, isEol, isVulnerable, kindLabel } from './technology';

interface DependencyTreeProps {
  graph: TechnologyGraph;
  selectedNodeId: number | null;
  onSelect: (nodeId: number) => void;
}

function FindingTag({ children, color }: { children: string; color: 'error.main' | 'warning.main' }) {
  return (
    <Box
      component="span"
      sx={{
        fontSize: 12,
        fontWeight: 650,
        color,
        border: 1,
        borderColor: color,
        borderRadius: 1,
        px: 0.75,
        lineHeight: '18px',
        whiteSpace: 'nowrap',
      }}
    >
      {children}
    </Box>
  );
}

function NodeLabel({ node, refType }: { node: TechnologyNode; refType: DependencyTreeItem['ref'] }) {
  const severity = highestSeverity(node.advisories);
  return (
    <Stack direction="row" spacing={1} useFlexGap sx={{ alignItems: 'center', flexWrap: 'wrap', py: 0.25 }}>
      <Typography component="span" sx={{ fontWeight: node.direct ? 650 : 500, fontSize: 14 }}>
        {node.name}
      </Typography>
      <Typography component="span" sx={{ fontFamily: fonts.mono, fontSize: 12.5, color: 'text.secondary' }}>
        {node.version}
      </Typography>
      {node.kind !== 'package' ? (
        <Typography component="span" sx={{ fontSize: 12, color: 'text.secondary' }}>
          {kindLabel(node.kind)}
        </Typography>
      ) : null}
      {isVulnerable(node) ? (
        <FindingTag color="error.main">
          {`${node.advisories.length} ${node.advisories.length === 1 ? 'advisory' : 'advisories'}${severity ? ` · ${severity.toLowerCase()}` : ''}`}
        </FindingTag>
      ) : null}
      {isEol(node) ? <FindingTag color="warning.main">end of life</FindingTag> : null}
      {refType === 'cycle' ? (
        <Typography component="span" sx={{ fontSize: 12, color: 'text.secondary', fontStyle: 'italic' }}>
          circular dependency
        </Typography>
      ) : null}
      {refType === 'repeat' ? (
        <Typography component="span" sx={{ fontSize: 12, color: 'text.secondary', fontStyle: 'italic' }}>
          dependencies shown above
        </Typography>
      ) : null}
    </Stack>
  );
}

function renderItems(items: readonly DependencyTreeItem[], byId: Map<number, TechnologyNode>) {
  return items.map((item) => {
    const node = byId.get(item.nodeId);
    if (!node) return null;
    return (
      <TreeItem key={item.key} itemId={item.key} label={<NodeLabel node={node} refType={item.ref} />}>
        {item.children.length > 0 ? renderItems(item.children, byId) : null}
      </TreeItem>
    );
  });
}

function findKeyMap(items: readonly DependencyTreeItem[], map = new Map<string, number>()): Map<string, number> {
  for (const item of items) {
    map.set(item.key, item.nodeId);
    findKeyMap(item.children, map);
  }
  return map;
}

export function DependencyTree({ graph, selectedNodeId, onSelect }: DependencyTreeProps) {
  const roots = useMemo(() => buildDependencyTree(graph.nodes, graph.edges), [graph]);
  const byId = useMemo(() => new Map(graph.nodes.map((n) => [n.id, n])), [graph]);
  const keyToNode = useMemo(() => findKeyMap(roots), [roots]);
  const [expanded, setExpanded] = useState<string[]>(() => collectKeys(roots, 1));
  const [selectedKey, setSelectedKey] = useState<string | null>(null);

  // Keep the highlighted item in sync when the selection comes from elsewhere (e.g. the URL).
  const effectiveSelected = selectedKey !== null && keyToNode.get(selectedKey) === selectedNodeId ? selectedKey : null;

  if (roots.length === 0) {
    return (
      <Paper variant="outlined" sx={{ p: 4, textAlign: 'center' }}>
        <Typography>This branch has no technologies recorded.</Typography>
      </Paper>
    );
  }

  return (
    <Stack spacing={1.5}>
      <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
        <Typography variant="body2" color="text.secondary" sx={{ flexGrow: 1 }}>
          Top level: direct dependencies and anything nothing else depends on. Use the arrow keys to move through the tree.
        </Typography>
        <Button size="small" onClick={() => setExpanded(collectKeys(roots, Infinity))}>
          Expand all
        </Button>
        <Button size="small" onClick={() => setExpanded([])}>
          Collapse all
        </Button>
      </Stack>
      <Paper variant="outlined" sx={{ p: 1, overflowX: 'auto' }}>
        <SimpleTreeView
          aria-label="Dependency tree"
          expandedItems={expanded}
          onExpandedItemsChange={(_e, ids) => setExpanded(ids)}
          selectedItems={effectiveSelected}
          onSelectedItemsChange={(_e, id) => {
            if (typeof id !== 'string') return;
            setSelectedKey(id);
            const nodeId = keyToNode.get(id);
            if (nodeId !== undefined) onSelect(nodeId);
          }}
          expansionTrigger="iconContainer"
        >
          {renderItems(roots, byId)}
        </SimpleTreeView>
      </Paper>
    </Stack>
  );
}
