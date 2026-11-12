import type { ApiErrorBody } from './types';

export const CSRF_COOKIE = 'XSRF-TOKEN';
export const CSRF_HEADER = 'X-XSRF-TOKEN';

export const CSRF_ERROR_CODE = 'invalid_csrf_token';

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
  const code = typeof body?.error === 'string' ? body.error : typeof body?.code === 'string' ? body.code : `http_${res.status}`;
  const message = typeof body?.message === 'string' ? body.message : undefined;
  return new ApiError(res.status, code, message);
}

async function send(method: Method, path: string, options: RequestOptions): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (options.body !== undefined) headers['Content-Type'] = 'application/json';
  if (method !== 'GET') {
    if (readCookie(CSRF_COOKIE) === null) {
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

async function sendWithCsrfRetry(method: Method, path: string, options: RequestOptions): Promise<Response> {
  let res = await send(method, path, options);
  if (res.status === 403 && method !== 'GET') {
    const err = await parseError(res.clone());
    if (err.code === CSRF_ERROR_CODE) {
      await refreshCsrf().catch(() => undefined);
      res = await send(method, path, options);
    }
  }
  if (!res.ok) throw await parseError(res);
  return res;
}

export async function requestBlob(path: string, options: Omit<RequestOptions, 'body'> = {}): Promise<Blob> {
  const res = await sendWithCsrfRetry('GET', path, options);
  return res.blob();
}

export async function request<T>(method: Method, path: string, options: RequestOptions = {}): Promise<T> {
  const res = await sendWithCsrfRetry(method, path, options);
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}
