import { isApiError } from '../api/client';
import { i18n } from '../i18n';
import { common } from '../i18n/en/common';

type ErrorCode = keyof typeof common.errors.codes;

const KNOWN_CODES = new Set<string>(Object.keys(common.errors.codes));
const CONTEXT_FIRST_CODES = new Set<string>(['bad_request', 'conflict', 'forbidden']);

function isKnownCode(code: string): code is ErrorCode {
  return KNOWN_CODES.has(code);
}

export function errorMessage(err: unknown, fallback?: string): string {
  const otherwise = fallback ?? i18n.t('common.errors.generic');
  if (isApiError(err)) {
    if (isKnownCode(err.code) && !(fallback && CONTEXT_FIRST_CODES.has(err.code))) {
      return i18n.t(`common.errors.codes.${err.code}`);
    }
    if (err.status === 429) return i18n.t('common.errors.tooManyAttempts');
    if (err.status >= 500) return i18n.t('common.errors.server');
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
