import { useMemo, useState } from 'react';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import Inventory2OutlinedIcon from '@mui/icons-material/Inventory2Outlined';
import UnfoldLessIcon from '@mui/icons-material/UnfoldLess';
import UnfoldMoreIcon from '@mui/icons-material/UnfoldMore';
import { SimpleTreeView } from '@mui/x-tree-view/SimpleTreeView';
import { TreeItem } from '@mui/x-tree-view/TreeItem';
import type { TechnologyGraph, TechnologyNode } from '../../api/types';
import { BreakableText } from '../../components/BreakableText';
import { EmptyState } from '../../components/EmptyState';
import { KindIcon } from '../../components/KindIcon';
import { EolBadge, SeverityBadge } from '../../components/SeverityBadge';
import { focusRing, fonts, selectableItemStyles } from '../../theme/theme';
import { buildDependencyTree, collectKeys, type DependencyTreeItem } from './dependencyTree';
import { highestSeverity, isEol, isVulnerable } from './technology';
import { useTranslation } from 'react-i18next';

interface DependencyTreeProps {
  graph: TechnologyGraph;
  selectedNodeId: number | null;
  onSelect: (nodeId: number) => void;
}

function RefNote({ children }: { children: string }) {
  return (
    <Typography component="span" sx={{ fontSize: 12, color: 'text.secondary', fontStyle: 'italic', whiteSpace: 'nowrap' }}>
      {children}
    </Typography>
  );
}

function NodeLabel({ node, refType }: { node: TechnologyNode; refType: DependencyTreeItem['ref'] }) {
  const { t } = useTranslation();
  const vulnerable = isVulnerable(node);
  const eol = isEol(node);
  return (
    <Stack direction="row" spacing={1} useFlexGap sx={{ alignItems: 'center', flexWrap: 'wrap', py: 0.5, minWidth: 0 }}>
      <Box sx={{ display: 'inline-flex', color: vulnerable || eol ? 'text.primary' : 'text.secondary', '& svg': { fontSize: 17 } }}>
        <KindIcon kind={node.kind} labelled />
      </Box>
      <Typography component="span" sx={{ fontWeight: node.direct ? 650 : 500, fontSize: 14, overflowWrap: 'break-word', minWidth: 0 }}>
        <BreakableText text={node.name} />
      </Typography>
      <Typography component="span" sx={{ fontFamily: fonts.mono, fontSize: 12.5, color: 'text.secondary' }}>
        {node.version}
      </Typography>
      {vulnerable ? <SeverityBadge severity={highestSeverity(node.advisories)} count={node.advisories.length} /> : null}
      {eol ? <EolBadge /> : null}
      {refType === 'cycle' ? <RefNote>{t('repos.tree.cycle')}</RefNote> : null}
      {refType === 'repeat' ? <RefNote>{t('repos.tree.repeat')}</RefNote> : null}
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
  const { t } = useTranslation();
  const roots = useMemo(() => buildDependencyTree(graph.nodes, graph.edges), [graph]);
  const byId = useMemo(() => new Map(graph.nodes.map((n) => [n.id, n])), [graph]);
  const keyToNode = useMemo(() => findKeyMap(roots), [roots]);
  const [expanded, setExpanded] = useState<string[]>(() => collectKeys(roots, 1));
  const [selectedKey, setSelectedKey] = useState<string | null>(null);

  // Keep the highlighted item in sync when the selection comes from elsewhere (e.g. the URL).
  const effectiveSelected = selectedKey !== null && keyToNode.get(selectedKey) === selectedNodeId ? selectedKey : null;

  if (roots.length === 0) {
    return (
      <EmptyState
        variant="plain"
        align="center"
        icon={<Inventory2OutlinedIcon />}
        title={t('repos.table.emptyTitle')}
        description={t('repos.table.emptyBody')}
      />
    );
  }

  return (
    <Box>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        spacing={{ xs: 1, sm: 2 }}
        sx={{ alignItems: { sm: 'center' }, px: { xs: 2, sm: 2.5 }, py: 1.5, borderBottom: 1, borderColor: 'divider' }}
      >
        <Typography variant="body2" color="text.secondary" sx={{ flexGrow: 1, maxWidth: 720 }}>
          {t('repos.tree.help')}
        </Typography>
        <Stack direction="row" spacing={1} sx={{ flexShrink: 0 }}>
          <Button size="small" variant="outlined" startIcon={<UnfoldMoreIcon />} onClick={() => setExpanded(collectKeys(roots, Infinity))}>
            {t('repos.tree.expandAll')}
          </Button>
          <Button size="small" variant="outlined" startIcon={<UnfoldLessIcon />} onClick={() => setExpanded([])}>
            {t('repos.tree.collapseAll')}
          </Button>
        </Stack>
      </Stack>
      <Box sx={{ px: { xs: 0.5, sm: 1.5 }, py: 1.5, overflowX: 'auto' }}>
        <SimpleTreeView
          aria-label={t('repos.tree.label')}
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
          sx={{
            '& .MuiTreeItem-content': {
              borderRadius: 1.5,
              py: 0.25,
              transition: 'background-color 120ms ease-out',
              ...selectableItemStyles('[data-selected]', '[data-focused]'),
            },
            '& .MuiTreeItem-root:focus-visible > .MuiTreeItem-content': { ...focusRing, outlineOffset: -2 },
            '& .MuiTreeItem-groupTransition': {
              ml: 1.5,
              pl: 1,
              borderLeft: 1,
              borderColor: 'dividerStrong',
            },
          }}
        >
          {renderItems(roots, byId)}
        </SimpleTreeView>
      </Box>
    </Box>
  );
}
