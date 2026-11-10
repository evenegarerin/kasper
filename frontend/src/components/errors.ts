import { isApiError } from '../api/client';
import { i18n } from '../i18n';

/** Human-readable message for an unexpected API failure. */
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
