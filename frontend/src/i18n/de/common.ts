import type { Translations } from '../types';

export const common: Translations['common'] = {
  meta: {
    title: 'Kasper: Dependency-Überwachung bei jedem Push',
    description:
      'Kasper überwacht die Pakete, Images und Runtimes deiner Repositories und schickt dir eine E-Mail, sobald eines davon verwundbar wird oder sein End of Life erreicht.',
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
    tryAgain: 'Erneut versuchen',
  },
  loading: 'Wird geladen …',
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
    failed: 'Kopieren fehlgeschlagen, markiere den Text stattdessen',
    code: 'Code kopieren',
  },
  code: {
    shell: 'Shell',
    label: 'Code',
    labelTitled: 'Code: {{title}}',
    loading: 'Code wird geladen',
    loadingTitled: '{{title}} wird geladen',
  },
  queryError: 'Konnte {{what}} nicht laden.',
  errors: {
    generic: 'Etwas ist schiefgelaufen. Versuch es noch einmal.',
    tooManyAttempts: 'Zu viele Versuche. Warte eine Minute und versuch es dann noch einmal.',
    server: 'Kasper hat gerade Probleme. Versuch es gleich noch einmal.',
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
    DAILY_DIGEST: 'Tägliche Zusammenfassung',
    OFF: 'Aus',
  },
};
