import { ApiError, request, requestBlob } from './client';
import type {
  ApiToken,
  CreatedApiToken,
  HookInfo,
  Id,
  MailLanguage,
  NotificationSettings,
  RepoDetail,
  RepoSummary,
  TechnologyGraph,
  User,
} from './types';

const enc = (value: Id) => encodeURIComponent(String(value));

const SHA256_HEX = /^[0-9a-f]{64}$/;

export async function getHookInfo(signal?: AbortSignal): Promise<HookInfo> {
  const info = await request<HookInfo | undefined>('GET', '/api/hook', { signal });
  if (!info || typeof info.url !== 'string' || !info.url || typeof info.sha256 !== 'string' || !SHA256_HEX.test(info.sha256)) {
    throw new ApiError(502, 'hook_invalid', 'The server returned an invalid hook release.');
  }
  return info;
}

export const authApi = {
  register: (email: string, password: string) =>
    request<void>('POST', '/api/auth/register', { body: { email, password } }),
  verify: (token: string) => request<void>('POST', '/api/auth/verify', { body: { token } }),
  login: (email: string, password: string) => request<User>('POST', '/api/auth/login', { body: { email, password } }),
  logout: () => request<void>('POST', '/api/auth/logout'),
  requestPasswordReset: (email: string) =>
    request<void>('POST', '/api/auth/password-reset/request', { body: { email } }),
  confirmPasswordReset: (token: string, password: string) =>
    request<void>('POST', '/api/auth/password-reset/confirm', { body: { token, password } }),
};

export const meApi = {
  get: (signal?: AbortSignal) => request<User>('GET', '/api/me', { signal }),
  addEmail: (email: string) => request<void>('POST', '/api/me/emails', { body: { email } }),
  removeEmail: (email: string) => request<void>('DELETE', `/api/me/emails/${encodeURIComponent(email)}`),
  updateMailLanguage: (mailLanguage: MailLanguage) => request<User>('PUT', '/api/me/mail-language', { body: { mailLanguage } }),
  exportData: (signal?: AbortSignal) => requestBlob('/api/me/export', { signal }),
  remove: (password: string) => request<void>('DELETE', '/api/me', { body: { password } }),
};

export const tokensApi = {
  list: (signal?: AbortSignal) => request<ApiToken[]>('GET', '/api/tokens', { signal }),
  create: (name: string) => request<CreatedApiToken>('POST', '/api/tokens', { body: { name } }),
  remove: (id: Id) => request<void>('DELETE', `/api/tokens/${enc(id)}`),
};

export const reposApi = {
  list: (signal?: AbortSignal) => request<RepoSummary[]>('GET', '/api/repos', { signal }),
  get: (id: Id, signal?: AbortSignal) => request<RepoDetail>('GET', `/api/repos/${enc(id)}`, { signal }),
  remove: (id: Id) => request<void>('DELETE', `/api/repos/${enc(id)}`),
  removeBranch: (id: Id, branchId: Id) => request<void>('DELETE', `/api/repos/${enc(id)}/branches/${enc(branchId)}`),
  technologies: (id: Id, branchId: Id, signal?: AbortSignal) =>
    request<TechnologyGraph>('GET', `/api/repos/${enc(id)}/branches/${enc(branchId)}/technologies`, { signal }),
};

export const notificationsApi = {
  get: (signal?: AbortSignal) => request<NotificationSettings>('GET', '/api/notification-settings', { signal }),
  update: (settings: NotificationSettings) =>
    request<NotificationSettings>('PUT', '/api/notification-settings', { body: settings }),
  unsubscribe: (token: string) => request<void>('POST', '/api/unsubscribe', { body: { token } }),
};
