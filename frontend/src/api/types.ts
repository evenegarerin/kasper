export type Id = number | string;

export interface ApiErrorBody {
  error: string;
  code?: string;
  message?: string;
}

export interface HookInfo {
  version: string;
  url: string;
  sha256: string;
}

export interface UserEmail {
  email: string;
  verified: boolean;
}

export type MailLanguage = 'en' | 'de';

export const MAIL_LANGUAGES: readonly MailLanguage[] = ['en', 'de'];

export interface User {
  id: Id;
  email: string;
  emails: UserEmail[];
  createdAt: string;
  mailLanguage: MailLanguage;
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

export type NotificationMode = 'ON' | 'OFF';

export const NOTIFICATION_MODES: readonly NotificationMode[] = ['ON', 'OFF'];

export const DEFAULT_NOTIFICATION_MODE: NotificationMode = 'ON';

export interface RepoNotificationOverride {
  repositoryId: Id;
  mode: NotificationMode;
}

export interface NotificationSettings {
  defaultMode: NotificationMode;
  repos: RepoNotificationOverride[];
}
