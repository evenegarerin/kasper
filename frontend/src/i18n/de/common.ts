import type { Translations } from '../types';

export const common: Translations['common'] = {
  meta: {
    title: 'Kasper: Dependency-Wächter für jeden Push',
    description:
      'Kasper behält die Pakete, Images und Runtimes deiner Repositories im Blick und schreibt dir, sobald eines davon verwundbar wird oder sein End of Life erreicht.',
  },
  language: {
    label: 'Sprache: {{language}}',
    menu: 'Sprache wählen',
    names: {
      en: 'English',
      de: 'Deutsch',
    },
  },
  colorMode: {
    toLight: 'Zum hellen Modus wechseln',
    toDark: 'Zum dunklen Modus wechseln',
  },
  actions: {
    cancel: 'Abbrechen',
    retry: 'Erneut versuchen',
    tryAgain: 'Noch mal versuchen',
  },
  loading: 'Lädt …',
  unknown: 'Unbekannt',
  time: {
    never: 'Nie',
    neverLower: 'nie',
    justNow: 'gerade eben',
  },
  copy: {
    copy: 'Kopieren',
    copied: 'Kopiert',
    toClipboard: 'In die Zwischenablage kopieren',
    failed: 'Kopieren hat nicht geklappt. Markier den Text einfach selbst.',
    code: 'Code kopieren',
  },
  code: {
    shell: 'Shell',
    label: 'Code',
    labelTitled: 'Code: {{title}}',
    loading: 'Code wird geladen',
    loadingTitled: '{{title}} wird geladen',
  },
  queryError: 'Wir konnten {{what}} nicht laden.',
  errors: {
    generic: 'Da ist was schiefgelaufen. Versuch es noch mal.',
    tooManyAttempts: 'Zu viele Versuche. Warte eine Minute und probier es dann noch mal.',
    server: 'Kasper hakt gerade. Versuch es gleich noch mal.',
    network: 'Kasper ist nicht erreichbar. Prüf deine Verbindung.',
  },
  severity: {
    CRITICAL: 'Kritisch',
    HIGH: 'Hoch',
    MODERATE: 'Mittel',
    LOW: 'Niedrig',
    unrated: 'Nicht bewertet',
  },
  findings: {
    none: 'Keine Befunde',
    endOfLife: 'End of Life',
    vulnerable: '{{n}} verwundbar',
    vulnerableHighest: '{{n}} verwundbar, höchste Stufe: {{severity}}',
    eolCount: '{{n}} End of Life',
    advisory_one: '{{count}} Sicherheitshinweis',
    advisory_other: '{{count}} Sicherheitshinweise',
  },
  kinds: {
    package: 'Paket',
    containerImage: 'Container-Image',
    runtime: 'Runtime',
  },
  notificationModes: {
    EVERY_SCAN: 'Bei jedem Push',
    FINDINGS_ONLY: 'Nur bei Befunden',
    DAILY_DIGEST: 'Täglicher Überblick',
    OFF: 'Aus',
  },
};
