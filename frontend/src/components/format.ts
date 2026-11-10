import { currentLanguage, i18n } from '../i18n';

interface Formatters {
  dateTime: Intl.DateTimeFormat;
  dateOnly: Intl.DateTimeFormat;
  relative: Intl.RelativeTimeFormat;
}

const cache = new Map<string, Formatters>();

function formatters(): Formatters {
  const locale = currentLanguage();
  let entry = cache.get(locale);
  if (!entry) {
    entry = {
      dateTime: new Intl.DateTimeFormat(locale, { dateStyle: 'medium', timeStyle: 'short' }),
      dateOnly: new Intl.DateTimeFormat(locale, { dateStyle: 'medium' }),
      relative: new Intl.RelativeTimeFormat(locale, { numeric: 'auto' }),
    };
    cache.set(locale, entry);
  }
  return entry;
}

function parse(iso: string | null | undefined): Date | null {
  if (!iso) return null;
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? null : d;
}

export function formatDateTime(iso: string | null | undefined, fallback = '—'): string {
  const d = parse(iso);
  return d ? formatters().dateTime.format(d) : fallback;
}

export function formatDate(iso: string | null | undefined, fallback = '—'): string {
  const d = parse(iso);
  return d ? formatters().dateOnly.format(d) : fallback;
}

const UNITS: Array<[Intl.RelativeTimeFormatUnit, number]> = [
  ['year', 365 * 24 * 3600],
  ['month', 30 * 24 * 3600],
  ['week', 7 * 24 * 3600],
  ['day', 24 * 3600],
  ['hour', 3600],
  ['minute', 60],
];

export function formatRelative(iso: string | null | undefined, fallback?: string, now: number = Date.now()): string {
  const d = parse(iso);
  if (!d) return fallback ?? i18n.t('common.time.never');
  const seconds = Math.round((d.getTime() - now) / 1000);
  for (const [unit, size] of UNITS) {
    if (Math.abs(seconds) >= size) return formatters().relative.format(Math.round(seconds / size), unit);
  }
  return i18n.t('common.time.justNow');
}
