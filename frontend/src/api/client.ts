import type { ApiErrorBody } from './types';

export const CSRF_COOKIE = 'XSRF-TOKEN';
export const CSRF_HEADER = 'X-XSRF-TOKEN';

/** Error codes the backend uses with 403 on purpose; any other 403 on a write is treated as a CSRF failure and retried once. */
const NON_CSRF_FORBIDDEN_CODES = new Set(['email_not_verified']);

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message?: string) {
    super(message || code || `Request failed with status ${status}`);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }
}

export function isApiError(err: unknown, status?: number): err is ApiError {
  return err instanceof ApiError && (status === undefined || err.status === status);
}

export function readCookie(name: string): string | null {
  if (typeof document === 'undefined') return null;
  for (const part of document.cookie.split(';')) {
    const [rawKey, ...rest] = part.trim().split('=');
    if (rawKey === name) return decodeURIComponent(rest.join('='));
  }
  return null;
}

let csrfRequest: Promise<void> | null = null;

/**
 * Asks the backend for a fresh CSRF cookie (`GET /api/csrf` → 204 + `XSRF-TOKEN` cookie).
 * Concurrent callers share one request.
 */
export function refreshCsrf(): Promise<void> {
  csrfRequest ??= fetch('/api/csrf', { method: 'GET', credentials: 'include' })
    .then((res) => {
      if (!res.ok && res.status !== 204) throw new ApiError(res.status, 'csrf_unavailable');
    })
    .finally(() => {
      csrfRequest = null;
    });
  return csrfRequest;
}

type Method = 'GET' | 'POST' | 'PUT' | 'DELETE';

interface RequestOptions {
  body?: unknown;
  signal?: AbortSignal;
}

async function parseError(res: Response): Promise<ApiError> {
  const body = (await res.json().catch(() => null)) as Partial<ApiErrorBody> | null;
  const code = typeof body?.error === 'string' ? body.error : `http_${res.status}`;
  const message = typeof body?.message === 'string' ? body.message : undefined;
  return new ApiError(res.status, code, message);
}

async function send(method: Method, path: string, options: RequestOptions): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (options.body !== undefined) headers['Content-Type'] = 'application/json';
  if (method !== 'GET') {
    if (readCookie(CSRF_COOKIE) === null) {
      // Best effort: the request below still runs and reports the real error if this fails.
      await refreshCsrf().catch(() => undefined);
    }
    const token = readCookie(CSRF_COOKIE);
    if (token !== null) headers[CSRF_HEADER] = token;
  }
  return fetch(path, {
    method,
    headers,
    credentials: 'include',
    body: options.body === undefined ? undefined : JSON.stringify(options.body),
    signal: options.signal,
  });
}

/**
 * Performs a JSON request against the Kasper API. Writes carry the CSRF header; a 403 that
 * is not a known application error is assumed to be a stale CSRF token and retried once
 * after refreshing it. Non-2xx responses throw {@link ApiError}.
 */
export async function request<T>(method: Method, path: string, options: RequestOptions = {}): Promise<T> {
  let res = await send(method, path, options);
  if (res.status === 403 && method !== 'GET') {
    const err = await parseError(res.clone());
    if (!NON_CSRF_FORBIDDEN_CODES.has(err.code)) {
      await refreshCsrf().catch(() => undefined);
      res = await send(method, path, options);
    }
  }
  if (!res.ok) throw await parseError(res);
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}
