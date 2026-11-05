import { describe, expect, it } from 'vitest';
import type { Branch } from '../../api/types';
import { selectBranch } from './selectBranch';

const branch = (id: number, name: string, lastScanAt: string | null): Branch => ({
  id,
  name,
  lastCommit: null,
  lastScanAt,
  findings: { vulnerable: 0, eol: 0 },
});

const branches = [
  branch(1, 'feature/x', '2026-11-04T10:00:00Z'),
  branch(2, 'main', '2026-10-01T10:00:00Z'),
  branch(3, 'release', '2026-11-05T10:00:00Z'),
];

describe('selectBranch', () => {
  it('defaults to the branch named by defaultBranch', () => {
    expect(selectBranch({ defaultBranch: 'main', branches }, null)?.id).toBe(2);
  });

  it('prefers the branch id from the URL', () => {
    expect(selectBranch({ defaultBranch: 'main', branches }, '1')?.id).toBe(1);
  });

  it('falls back to the default when the URL id is unknown', () => {
    expect(selectBranch({ defaultBranch: 'main', branches }, '999')?.id).toBe(2);
  });

  it('falls back to the most recently scanned branch when the default is gone', () => {
    expect(selectBranch({ defaultBranch: 'gone', branches }, null)?.id).toBe(3);
    expect(selectBranch({ defaultBranch: null, branches }, null)?.id).toBe(3);
  });

  it('returns undefined without branches', () => {
    expect(selectBranch({ defaultBranch: 'main', branches: [] }, null)).toBeUndefined();
  });
});
