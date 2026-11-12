import { describe, expect, it } from 'vitest';
import { ApiError } from '../api/client';
import { changeLanguage, i18n } from '../i18n';
import { errorMessage } from './errors';

describe('errorMessage', () => {
  it('translates known backend codes instead of showing the backend text', async () => {
    await changeLanguage('de');
    expect(errorMessage(new ApiError(429, 'rate_limited', 'Too many requests, try again later'))).toBe(
      i18n.t('common.errors.codes.rate_limited'),
    );
    expect(errorMessage(new ApiError(413, 'payload_too_large', 'Payload exceeds 1 bytes'))).toBe('Das sind zu viele Daten auf einmal.');
    expect(errorMessage(new ApiError(403, 'invalid_csrf_token', 'Missing or invalid CSRF token'))).not.toContain('CSRF token');
  });

  it('falls back to a translated generic message for unknown codes', async () => {
    await changeLanguage('de');
    expect(errorMessage(new ApiError(400, 'something_new', 'Some English text'))).toBe(i18n.t('common.errors.generic'));
    expect(errorMessage(new ApiError(400, 'something_new', 'Some English text'), 'Eigener Text')).toBe('Eigener Text');
    expect(errorMessage(new ApiError(502, 'http_502'))).toBe(i18n.t('common.errors.server'));
    expect(errorMessage(new ApiError(429, 'http_429'))).toBe(i18n.t('common.errors.tooManyAttempts'));
  });

  it('prefers the caller fallback over generic status codes', () => {
    expect(errorMessage(new ApiError(409, 'conflict', 'x'), 'Could not add the address.')).toBe('Could not add the address.');
    expect(errorMessage(new ApiError(409, 'conflict', 'x'))).toBe(i18n.t('common.errors.codes.conflict'));
  });

  it('reports network failures', () => {
    expect(errorMessage(new TypeError('Failed to fetch'))).toBe(i18n.t('common.errors.network'));
  });
});
