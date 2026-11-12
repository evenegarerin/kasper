import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { server } from '../test/server';
import { ApiError, CSRF_HEADER, request } from './client';

describe('api client', () => {
  it('fetches a CSRF cookie before the first write and sends it as a header', async () => {
    let seenHeader: string | null = null;
    server.use(
      http.post('/api/echo', ({ request: req }) => {
        seenHeader = req.headers.get(CSRF_HEADER);
        return HttpResponse.json({ ok: true });
      }),
    );
    await expect(request('POST', '/api/echo', { body: {} })).resolves.toEqual({ ok: true });
    expect(seenHeader).toMatch(/^csrf-/);
    expect(document.cookie).toContain(`XSRF-TOKEN=${seenHeader}`);
  });

  it('retries a write once with a fresh token after a CSRF rejection', async () => {
    let calls = 0;
    server.use(
      http.post('/api/flaky', () => {
        calls++;
        return calls === 1 ? HttpResponse.json({ error: 'invalid_csrf_token' }, { status: 403 }) : new HttpResponse(null, { status: 204 });
      }),
    );
    await expect(request('POST', '/api/flaky')).resolves.toBeUndefined();
    expect(calls).toBe(2);
  });

  it('does not retry known 403 application errors and exposes the error code', async () => {
    let calls = 0;
    server.use(
      http.post('/api/auth/login', () => {
        calls++;
        return HttpResponse.json({ error: 'email_not_verified', message: 'Verify first' }, { status: 403 });
      }),
    );
    const err = await request('POST', '/api/auth/login', { body: {} }).catch((e: unknown) => e);
    expect(err).toBeInstanceOf(ApiError);
    expect(err).toMatchObject({ status: 403, code: 'email_not_verified', message: 'Verify first' });
    expect(calls).toBe(1);
  });

  it('does not retry a write on a 403 that is not a CSRF rejection', async () => {
    let calls = 0;
    server.use(
      http.delete('/api/repos/1', () => {
        calls++;
        return HttpResponse.json({ error: 'forbidden', message: 'Access denied' }, { status: 403 });
      }),
    );
    const err = await request('DELETE', '/api/repos/1').catch((e: unknown) => e);
    expect(err).toMatchObject({ status: 403, code: 'forbidden' });
    expect(calls).toBe(1);
  });

  it('reads the error code from a code field as well', async () => {
    server.use(http.post('/api/upload', () => HttpResponse.json({ code: 'payload_too_large' }, { status: 413 })));
    const err = await request('POST', '/api/upload', { body: {} }).catch((e: unknown) => e);
    expect(err).toMatchObject({ status: 413, code: 'payload_too_large' });
  });

  it('does not send the CSRF header on GET', async () => {
    let seenHeader: string | null = 'unset';
    server.use(
      http.get('/api/thing', ({ request: req }) => {
        seenHeader = req.headers.get(CSRF_HEADER);
        return HttpResponse.json([]);
      }),
    );
    await request('GET', '/api/thing');
    expect(seenHeader).toBeNull();
  });
});
