import type { TechnologyNode } from '../../api/types';
import { highestSeverity, severityRank } from '../../components/severity';

// Severity helpers moved to components/severity; re-exported for existing callers.
export { highestSeverity, severityRank };

export const KIND_LABELS: Record<string, string> = {
  package: 'Package',
  'container-image': 'Container image',
  runtime: 'Runtime',
};

export function kindLabel(kind: string): string {
  return KIND_LABELS[kind] ?? kind.charAt(0).toUpperCase() + kind.slice(1).replace(/[-_]/g, ' ');
}

export function isVulnerable(node: TechnologyNode): boolean {
  return node.advisories.length > 0;
}

export function isEol(node: TechnologyNode): boolean {
  return node.eol?.isEol === true;
}

export function hasFindings(node: TechnologyNode): boolean {
  return isVulnerable(node) || isEol(node);
}

export function matchesSearch(node: TechnologyNode, query: string): boolean {
  const q = query.trim().toLowerCase();
  if (!q) return true;
  return [node.name, node.version, node.ecosystem, node.purl ?? '', node.kind].some((v) => v.toLowerCase().includes(q));
}

export interface TableFilters {
  kind: string;
  onlyFindings: boolean;
  query: string;
}

function findingWeight(node: TechnologyNode): number {
  return (node.advisories.length > 0 ? 10 + severityRank(highestSeverity(node.advisories)) : 0) + (isEol(node) ? 5 : 0);
}

export function filterTechnologies(nodes: readonly TechnologyNode[], filters: TableFilters): TechnologyNode[] {
  return nodes
    .filter((n) => (filters.kind ? n.kind === filters.kind : true))
    .filter((n) => (filters.onlyFindings ? hasFindings(n) : true))
    .filter((n) => matchesSearch(n, filters.query))
    .sort((a, b) => findingWeight(b) - findingWeight(a) || a.name.localeCompare(b.name));
}

