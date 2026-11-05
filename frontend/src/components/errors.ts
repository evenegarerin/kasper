import { isApiError } from '../api/client';

/** Human-readable message for an unexpected API failure. */
export function errorMessage(err: unknown, fallback = 'Something went wrong. Try again.'): string {
  if (isApiError(err)) {
    if (err.status === 429) return 'Too many attempts. Wait a minute and try again.';
    if (err.status >= 500) return 'Kasper is having trouble right now. Try again in a moment.';
    if (err.message && err.message !== err.code) return err.message;
    return fallback;
  }
  if (err instanceof TypeError) return 'Could not reach Kasper. Check your connection.';
  return fallback;
}
