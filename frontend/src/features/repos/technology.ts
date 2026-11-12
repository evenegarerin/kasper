import type { Component } from '../../api/types';
import { highestSeverity, severityRank } from '../../components/severity';
import { i18n } from '../../i18n';

export { highestSeverity, severityRank };

const KIND_KEYS = {
  library: 'library',
  container: 'container',
  platform: 'platform',
  framework: 'framework',
  application: 'application',
  'operating-system': 'operatingSystem',
} as const;

function isKnownKind(kind: string): kind is keyof typeof KIND_KEYS {
  return Object.hasOwn(KIND_KEYS, kind);
}

export function kindLabel(kind: string): string {
  if (isKnownKind(kind)) return i18n.t(`common.kinds.${KIND_KEYS[kind]}`);
  return kind.charAt(0).toUpperCase() + kind.slice(1).replace(/[-_]/g, ' ');
}

export function isVulnerable(node: Component): boolean {
  return node.advisories.length > 0;
}

export function isEol(node: Component): boolean {
  return node.eol?.isEol === true;
}

export function hasFindings(node: Component): boolean {
  return isVulnerable(node) || isEol(node);
}

export function matchesSearch(node: Component, query: string): boolean {
  const q = query.trim().toLowerCase();
  if (!q) return true;
  return [node.fullName, node.version ?? '', node.ecosystem, node.purl ?? '', node.type].some((v) => v.toLowerCase().includes(q));
}

export function compareVersions(a: string | null, b: string | null): number {
  if (a === b) return 0;
  if (a === null) return 1;
  if (b === null) return -1;
  return a.localeCompare(b);
}

export interface TableFilters {
  kind: string;
  onlyFindings: boolean;
  query: string;
}

function findingWeight(node: Component): number {
  return (node.advisories.length > 0 ? 10 + severityRank(highestSeverity(node.advisories)) : 0) + (isEol(node) ? 5 : 0);
}

export function filterComponents(nodes: readonly Component[], filters: TableFilters): Component[] {
  return nodes
    .filter((n) => (filters.kind ? n.type === filters.kind : true))
    .filter((n) => (filters.onlyFindings ? hasFindings(n) : true))
    .filter((n) => matchesSearch(n, filters.query))
    .sort((a, b) => findingWeight(b) - findingWeight(a) || a.fullName.localeCompare(b.fullName) || compareVersions(a.version, b.version));
}

