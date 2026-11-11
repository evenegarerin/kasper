import type { Advisory, KnownSeverity } from '../api/types';
import { i18n } from '../i18n';
import type { ToneName } from '../theme/theme';

export const SEVERITY_LEVELS: readonly KnownSeverity[] = ['CRITICAL', 'HIGH', 'MODERATE', 'LOW'];

const SEVERITY_RANK: Record<string, number> = { CRITICAL: 4, HIGH: 3, MODERATE: 2, MEDIUM: 2, LOW: 1 };

export function severityRank(severity: string | null | undefined): number {
  return severity ? (SEVERITY_RANK[severity.toUpperCase()] ?? 0) : 0;
}

export function normalizeSeverity(severity: string | null | undefined): KnownSeverity | null {
  const rank = severityRank(severity);
  return rank === 0 ? null : SEVERITY_LEVELS[4 - rank];
}

export function compareSeverity(a: string | null | undefined, b: string | null | undefined): number {
  return severityRank(b) - severityRank(a);
}

export function highestSeverity(advisories: readonly Pick<Advisory, 'severity'>[]): string | null {
  let best: string | null = null;
  for (const a of advisories) {
    if (a.severity && severityRank(a.severity) >= severityRank(best)) best = a.severity;
  }
  return best;
}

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

export function severityLabel(severity: string | null | undefined): string {
  const known = normalizeSeverity(severity);
  if (known) return i18n.t(`common.severity.${known}`);
  if (!severity) return i18n.t('common.severity.unrated');
  return severity.charAt(0).toUpperCase() + severity.slice(1).toLowerCase();
}
