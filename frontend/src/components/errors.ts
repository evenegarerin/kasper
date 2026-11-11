import { isApiError } from '../api/client';
import { i18n } from '../i18n';

export function errorMessage(err: unknown, fallback?: string): string {
  const otherwise = fallback ?? i18n.t('common.errors.generic');
  if (isApiError(err)) {
    if (err.status === 429) return i18n.t('common.errors.tooManyAttempts');
    if (err.status >= 500) return i18n.t('common.errors.server');
    if (err.message && err.message !== err.code) return err.message;
    return otherwise;
  }
  if (err instanceof TypeError) return i18n.t('common.errors.network');
  return otherwise;
}

const EMAIL_SHAPE = /^[^\s@]+@[^\s@.]+(\.[^\s@.]+)+$/;

export function looksLikeEmail(value: string): boolean {
  return EMAIL_SHAPE.test(value.trim());
}

export function rejectedFields(err: unknown): string[] {
  if (!isApiError(err, 400) || err.code !== 'validation_failed') return [];
  return err.message
    .split(';')
    .map((part) => /^\s*([\w.[\]]+)\s*:/.exec(part)?.[1])
    .filter((field): field is string => field !== undefined);
}

export function isEmailRejected(err: unknown): boolean {
  return rejectedFields(err).includes('email');
}
