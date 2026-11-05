import type { TechnologyEdge, TechnologyNode } from '../../api/types';

export interface DependencyTreeItem {
  /** Unique per position in the tree (a node can appear under several parents). */
  key: string;
  nodeId: number;
  children: DependencyTreeItem[];
  /**
   * `cycle`: the node is already an ancestor on this path, so it is not expanded again.
   * `repeat`: the node was fully expanded elsewhere in the tree; shown as a leaf to keep
   * the tree linear in size instead of exponential.
   */
  ref: 'cycle' | 'repeat' | null;
}

const KIND_ORDER: Record<string, number> = { runtime: 0, 'container-image': 1, package: 2 };

function compareNodes(a: TechnologyNode, b: TechnologyNode): number {
  const kind = (KIND_ORDER[a.kind] ?? 3) - (KIND_ORDER[b.kind] ?? 3);
  if (kind !== 0) return kind;
  return a.name.localeCompare(b.name) || a.version.localeCompare(b.version) || a.id - b.id;
}

/**
 * Builds a display tree from the flat `nodes` + `edges` graph returned by the API.
 *
 * Roots are nodes marked `direct` plus nodes that have no parent; they are expanded at the
 * top level only. Edges referencing unknown nodes and duplicate edges are ignored. Every other
 * node is expanded only at its first occurrence
 * (depth-first, roots in sorted order); later occurrences become `repeat` leaves and back
 * edges become `cycle` leaves. Nodes only reachable through a cycle with no root are added
 * as extra roots so nothing is silently dropped.
 */
export function buildDependencyTree(nodes: readonly TechnologyNode[], edges: readonly TechnologyEdge[]): DependencyTreeItem[] {
  const byId = new Map<number, TechnologyNode>();
  for (const node of nodes) byId.set(node.id, node);

  const children = new Map<number, number[]>();
  const hasParent = new Set<number>();
  const seenEdges = new Set<string>();
  for (const { parent, child } of edges) {
    if (!byId.has(parent) || !byId.has(child)) continue;
    const edgeKey = `${parent}>${child}`;
    if (seenEdges.has(edgeKey)) continue;
    seenEdges.add(edgeKey);
    const list = children.get(parent);
    if (list) list.push(child);
    else children.set(parent, [child]);
    if (parent !== child) hasParent.add(child);
  }
  for (const list of children.values()) {
    list.sort((a, b) => compareNodes(byId.get(a)!, byId.get(b)!));
  }

  const sorted = [...byId.values()].sort(compareNodes);
  const rootIds = sorted.filter((n) => n.direct || !hasParent.has(n.id)).map((n) => n.id);

  // Roots are always expanded at the top level; elsewhere they appear as `repeat` leaves.
  const rootSet = new Set(rootIds);
  const expanded = new Set<number>();

  // Iterative DFS so very deep graphs cannot overflow the call stack.
  const buildFrom = (rootId: number, rootKey: string): DependencyTreeItem => {
    const root: DependencyTreeItem = { key: rootKey, nodeId: rootId, children: [], ref: null };
    expanded.add(rootId);
    const stack: Array<{ item: DependencyTreeItem; ancestors: Set<number> }> = [
      { item: root, ancestors: new Set([rootId]) },
    ];
    while (stack.length > 0) {
      const { item, ancestors } = stack.pop()!;
      const toVisit: Array<{ item: DependencyTreeItem; ancestors: Set<number> }> = [];
      for (const childId of children.get(item.nodeId) ?? []) {
        const key = `${item.key}/${childId}`;
        if (ancestors.has(childId)) {
          item.children.push({ key, nodeId: childId, children: [], ref: 'cycle' });
        } else if (expanded.has(childId) || rootSet.has(childId)) {
          item.children.push({ key, nodeId: childId, children: [], ref: 'repeat' });
        } else {
          expanded.add(childId);
          const child: DependencyTreeItem = { key, nodeId: childId, children: [], ref: null };
          item.children.push(child);
          toVisit.push({ item: child, ancestors: new Set([...ancestors, childId]) });
        }
      }
      // Reverse so the first child is expanded first (pre-order, top-to-bottom).
      for (let i = toVisit.length - 1; i >= 0; i--) stack.push(toVisit[i]);
    }
    return root;
  };

  const roots: DependencyTreeItem[] = [];
  for (const id of rootIds) {
    if (expanded.has(id)) {
      roots.push({ key: String(id), nodeId: id, children: [], ref: 'repeat' });
    } else {
      roots.push(buildFrom(id, String(id)));
    }
  }
  for (const node of sorted) {
    if (!expanded.has(node.id)) roots.push(buildFrom(node.id, String(node.id)));
  }
  return roots;
}

/** Depth-first order of keys, used to expand the first levels by default. */
export function collectKeys(items: readonly DependencyTreeItem[], maxDepth: number, depth = 0): string[] {
  if (depth >= maxDepth) return [];
  return items.flatMap((item) =>
    item.children.length > 0 ? [item.key, ...collectKeys(item.children, maxDepth, depth + 1)] : [],
  );
}
