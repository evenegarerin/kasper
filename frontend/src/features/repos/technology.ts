import type { Advisory, TechnologyNode } from '../../api/types';

export const KIND_LABELS: Record<string, string> = {
  package: 'Package',
  'container-image': 'Container image',
  runtime: 'Runtime',
};

export function kindLabel(kind: string): string {
  return KIND_LABELS[kind] ?? kind.charAt(0).toUpperCase() + kind.slice(1).replace(/[-_]/g, ' ');
}

const SEVERITY_RANK: Record<string, number> = { CRITICAL: 4, HIGH: 3, MODERATE: 2, MEDIUM: 2, LOW: 1 };

export function severityRank(severity: string | null): number {
  return severity ? (SEVERITY_RANK[severity.toUpperCase()] ?? 0) : 0;
}

export function highestSeverity(advisories: readonly Advisory[]): string | null {
  let best: string | null = null;
  for (const a of advisories) {
    if (a.severity && severityRank(a.severity) >= severityRank(best)) best = a.severity;
  }
  return best;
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

