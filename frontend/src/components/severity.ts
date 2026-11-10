import type { Advisory, KnownSeverity } from '../api/types';
import { i18n } from '../i18n';
import type { ToneName } from '../theme/theme';

/** Known severities, highest first. */
export const SEVERITY_LEVELS: readonly KnownSeverity[] = ['CRITICAL', 'HIGH', 'MODERATE', 'LOW'];

const SEVERITY_RANK: Record<string, number> = { CRITICAL: 4, HIGH: 3, MODERATE: 2, MEDIUM: 2, LOW: 1 };

/** 4 = critical … 1 = low, 0 = null or unknown. Case-insensitive; MEDIUM counts as MODERATE. */
export function severityRank(severity: string | null | undefined): number {
  return severity ? (SEVERITY_RANK[severity.toUpperCase()] ?? 0) : 0;
}

/** Maps any backend value onto a known level, or null when unrated/unknown. */
export function normalizeSeverity(severity: string | null | undefined): KnownSeverity | null {
  const rank = severityRank(severity);
  return rank === 0 ? null : SEVERITY_LEVELS[4 - rank];
}

/** Sort comparator, highest severity first: `advisories.sort((a, b) => compareSeverity(a.severity, b.severity))`. */
export function compareSeverity(a: string | null | undefined, b: string | null | undefined): number {
  return severityRank(b) - severityRank(a);
}

/** The highest severity among the advisories, as reported by the backend (raw string), or null. */
export function highestSeverity(advisories: readonly Pick<Advisory, 'severity'>[]): string | null {
  let best: string | null = null;
  for (const a of advisories) {
    if (a.severity && severityRank(a.severity) >= severityRank(best)) best = a.severity;
  }
  return best;
}

/** Visual tone for a severity; unknown or null severities are "unrated". */
export function severityTone(severity: string | null | undefined): ToneName {
  switch (normalizeSeverity(severity)) {
    case 'CRITICAL':
      return 'critical';
    case 'HIGH':
      return 'high';
    case 'MODERATE':
      return 'moderate';
    case 'LOW':
      return 'low';
    default:
      return 'unrated';
  }
}

/** Sentence-case label: "Critical", "High", "Moderate", "Low", "Unrated". Unknown values are shown as given. */
export function severityLabel(severity: string | null | undefined): string {
  const known = normalizeSeverity(severity);
  if (known) return i18n.t(`common.severity.${known}`);
  if (!severity) return i18n.t('common.severity.unrated');
  return severity.charAt(0).toUpperCase() + severity.slice(1).toLowerCase();
}
