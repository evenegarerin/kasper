/**
 * Types for the Kasper dashboard API. Field names mirror the JSON contract (camelCase,
 * ISO-8601 timestamps as strings).
 */

/** Entity ids other than technology node ids are not typed by the contract; accept both. */
export type Id = number | string;

export interface ApiErrorBody {
  error: string;
  message?: string;
}

/** `GET /api/hook`: the released pre-push hook the setup snippet pins. 503 `hook_unavailable` until it is released. */
export interface HookInfo {
  version: string;
  url: string;
  /** 64 lowercase hex characters. */
  sha256: string;
}

export interface UserEmail {
  email: string;
  verified: boolean;
}

export interface User {
  id: Id;
  email: string;
  emails: UserEmail[];
  createdAt: string;
}

export interface ApiToken {
  id: Id;
  name: string;
  createdAt: string;
  lastUsedAt: string | null;
}

export interface CreatedApiToken {
  id: Id;
  name: string;
  createdAt: string;
  token: string;
}

export interface FindingCounts {
  vulnerable: number;
  eol: number;
}

export interface RepoSummary {
  id: Id;
  remoteUrl: string;
  displayName: string;
  /** Branch name, not id. */
  defaultBranch: string | null;
  branchCount: number;
  lastScanAt: string | null;
  findings: FindingCounts;
}

export interface Branch {
  id: Id;
  name: string;
  lastCommit: string | null;
  lastScanAt: string | null;
  findings: FindingCounts;
}

export interface RepoDetail {
  id: Id;
  remoteUrl: string;
  displayName: string;
  defaultBranch: string | null;
  branches: Branch[];
}

export type KnownTechnologyKind = 'package' | 'container-image' | 'runtime';
/** Unknown kinds from newer backends are kept as plain strings and shown generically. */
export type TechnologyKind = KnownTechnologyKind | (string & {});

export type KnownSeverity = 'CRITICAL' | 'HIGH' | 'MODERATE' | 'LOW';

export interface Advisory {
  id: string;
  source: string;
  summary: string;
  severity: KnownSeverity | (string & {}) | null;
  url: string | null;
}

export interface EolInfo {
  isEol: boolean;
  eolDate: string | null;
  product: string;
  cycle: string;
}

export interface TechnologyNode {
  id: number;
  kind: TechnologyKind;
  ecosystem: string;
  name: string;
  version: string;
  purl: string | null;
  direct: boolean;
  advisories: Advisory[];
  eol: EolInfo | null;
}

export interface TechnologyEdge {
  parent: number;
  child: number;
}

export interface TechnologyGraph {
  nodes: TechnologyNode[];
  edges: TechnologyEdge[];
}

export type NotificationMode = 'EVERY_SCAN' | 'FINDINGS_ONLY' | 'DAILY_DIGEST' | 'OFF';

export const NOTIFICATION_MODES: readonly NotificationMode[] = ['EVERY_SCAN', 'FINDINGS_ONLY', 'DAILY_DIGEST', 'OFF'];

export const NOTIFICATION_MODE_LABELS: Record<NotificationMode, string> = {
  EVERY_SCAN: 'Every push',
  FINDINGS_ONLY: 'Only when there are findings',
  DAILY_DIGEST: 'Daily digest',
  OFF: 'Off',
};

export const DEFAULT_NOTIFICATION_MODE: NotificationMode = 'FINDINGS_ONLY';

export interface RepoNotificationOverride {
  repositoryId: Id;
  mode: NotificationMode;
}

export interface NotificationSettings {
  defaultMode: NotificationMode;
  repos: RepoNotificationOverride[];
}
