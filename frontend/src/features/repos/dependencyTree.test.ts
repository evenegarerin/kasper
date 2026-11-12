import { describe, expect, it } from 'vitest';
import type { Component, ComponentDependency } from '../../api/types';
import { buildDependencyTree, collectKeys, type DependencyTreeItem } from './dependencyTree';

const node = (id: number, name: string, direct = false, type = 'library', version: string | null = '1.0.0'): Component => ({
  id,
  type,
  group: null,
  name,
  fullName: name,
  version,
  purl: null,
  ecosystem: 'npm',
  direct,
  location: null,
  advisories: [],
  eol: null,
});

function toDependencies(edges: Array<[number, number]>): ComponentDependency[] {
  const byRef = new Map<number, number[]>();
  for (const [parent, child] of edges) byRef.set(parent, [...(byRef.get(parent) ?? []), child]);
  return [...byRef.entries()].map(([ref, dependsOn]) => ({ ref, dependsOn }));
}

function shape(items: DependencyTreeItem[], names: Map<number, string>): string[] {
  return items.map((i) => {
    const label = names.get(i.nodeId)! + (i.ref === 'cycle' ? '(cycle)' : i.ref === 'repeat' ? '(repeat)' : '');
    return i.children.length ? `${label}[${shape(i.children, names).join(',')}]` : label;
  });
}

function build(nodes: Component[], edges: Array<[number, number]>) {
  const tree = buildDependencyTree(nodes, toDependencies(edges));
  return { tree, shape: shape(tree, new Map(nodes.map((n) => [n.id, n.name]))) };
}

describe('buildDependencyTree', () => {
  it('uses direct nodes and parentless nodes as roots', () => {
    const { shape: s } = build(
      [node(1, 'app-dep', true), node(2, 'child'), node(3, 'orphan'), node(4, 'direct-with-parent', true)],
      [
        [1, 2],
        [1, 4],
      ],
    );
    expect(s).toEqual(['app-dep[child,direct-with-parent(repeat)]', 'direct-with-parent', 'orphan']);
  });

  it('stops at cycles and marks the back edge', () => {
    const { shape: s, tree } = build(
      [node(1, 'a', true), node(2, 'b'), node(3, 'c')],
      [
        [1, 2],
        [2, 3],
        [3, 1],
      ],
    );
    expect(s).toEqual(['a[b[c[a(cycle)]]]']);
    expect(tree[0].children[0].children[0].children[0].children).toEqual([]);
  });

  it('handles self-loops', () => {
    const { shape: s } = build([node(1, 'self', true)], [[1, 1]]);
    expect(s).toEqual(['self[self(cycle)]']);
  });

  it('keeps nodes that are only reachable inside a rootless cycle', () => {
    const { shape: s } = build(
      [node(1, 'x'), node(2, 'y')],
      [
        [1, 2],
        [2, 1],
      ],
    );
    expect(s).toEqual(['x[y[x(cycle)]]']);
  });

  it('expands shared dependencies once and marks later occurrences', () => {
    const { shape: s } = build(
      [node(1, 'left', true), node(2, 'right', true), node(3, 'shared'), node(4, 'leaf')],
      [
        [1, 3],
        [2, 3],
        [3, 4],
      ],
    );
    expect(s).toEqual(['left[shared[leaf]]', 'right[shared(repeat)]']);
  });

  it('ignores edges to unknown nodes and duplicate edges', () => {
    const { shape: s } = build(
      [node(1, 'a', true), node(2, 'b')],
      [
        [1, 2],
        [1, 2],
        [1, 99],
        [98, 2],
      ],
    );
    expect(s).toEqual(['a[b]']);
  });

  it('gives every tree item a unique key', () => {
    const { tree } = build(
      [node(1, 'a', true), node(2, 'b', true), node(3, 'c')],
      [
        [1, 3],
        [2, 3],
        [3, 1],
      ],
    );
    const keys: string[] = [];
    const walk = (items: DependencyTreeItem[]) => items.forEach((i) => (keys.push(i.key), walk(i.children)));
    walk(tree);
    expect(new Set(keys).size).toBe(keys.length);
  });

  it('orders platforms and containers before other types', () => {
    const { shape: s } = build(
      [node(1, 'zlib', true), node(2, 'nodejs', true, 'platform'), node(3, 'alpine', true, 'container'), node(4, 'app', true, 'application')],
      [],
    );
    expect(s).toEqual(['nodejs', 'alpine', 'app', 'zlib']);
  });

  it('sorts components without a version after versioned ones of the same name', () => {
    const { tree } = build(
      [node(1, 'actions/checkout', true, 'library', null), node(2, 'actions/checkout', true, 'library', '4.1.2'), node(3, 'actions/cache', true, 'library', null)],
      [],
    );
    expect(tree.map((i) => i.nodeId)).toEqual([3, 2, 1]);
  });

  it('collects expandable keys up to a depth', () => {
    const { tree } = build(
      [node(1, 'a', true), node(2, 'b'), node(3, 'c')],
      [
        [1, 2],
        [2, 3],
      ],
    );
    expect(collectKeys(tree, 1)).toEqual(['1']);
    expect(collectKeys(tree, Infinity)).toEqual(['1', '1/2']);
  });
});
