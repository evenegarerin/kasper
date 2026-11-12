import type { Component, ComponentDependency } from '../../api/types';
import { compareVersions } from './technology';

export interface DependencyTreeItem {
  key: string;
  nodeId: number;
  children: DependencyTreeItem[];
  ref: 'cycle' | 'repeat' | null;
}

const TYPE_ORDER: Record<string, number> = { platform: 0, container: 1 };

function compareNodes(a: Component, b: Component): number {
  const type = (TYPE_ORDER[a.type] ?? 2) - (TYPE_ORDER[b.type] ?? 2);
  if (type !== 0) return type;
  return a.fullName.localeCompare(b.fullName) || compareVersions(a.version, b.version) || a.id - b.id;
}

export function buildDependencyTree(nodes: readonly Component[], dependencies: readonly ComponentDependency[]): DependencyTreeItem[] {
  const byId = new Map<number, Component>();
  for (const node of nodes) byId.set(node.id, node);

  const children = new Map<number, number[]>();
  const hasParent = new Set<number>();
  const seenEdges = new Set<string>();
  for (const { ref: parent, dependsOn } of dependencies) {
    for (const child of dependsOn) {
      if (!byId.has(parent) || !byId.has(child)) continue;
      const edgeKey = `${parent}>${child}`;
      if (seenEdges.has(edgeKey)) continue;
      seenEdges.add(edgeKey);
      const list = children.get(parent);
      if (list) list.push(child);
      else children.set(parent, [child]);
      if (parent !== child) hasParent.add(child);
    }
  }
  for (const list of children.values()) {
    list.sort((a, b) => compareNodes(byId.get(a)!, byId.get(b)!));
  }

  const sorted = [...byId.values()].sort(compareNodes);
  const rootIds = sorted.filter((n) => n.direct || !hasParent.has(n.id)).map((n) => n.id);

  const rootSet = new Set(rootIds);
  const expanded = new Set<number>();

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

export function collectKeys(items: readonly DependencyTreeItem[], maxDepth: number, depth = 0): string[] {
  if (depth >= maxDepth) return [];
  return items.flatMap((item) =>
    item.children.length > 0 ? [item.key, ...collectKeys(item.children, maxDepth, depth + 1)] : [],
  );
}
