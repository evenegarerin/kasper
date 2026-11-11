import type { Branch, RepoDetail } from '../../api/types';

export function selectBranch(repo: Pick<RepoDetail, 'defaultBranch' | 'branches'>, branchParam: string | null): Branch | undefined {
  const { branches } = repo;
  if (branches.length === 0) return undefined;
  if (branchParam !== null) {
    const fromParam = branches.find((b) => String(b.id) === branchParam);
    if (fromParam) return fromParam;
  }
  const byDefault = branches.find((b) => b.name === repo.defaultBranch);
  if (byDefault) return byDefault;
  return [...branches].sort((a, b) => (b.lastScanAt ?? '').localeCompare(a.lastScanAt ?? ''))[0];
}
