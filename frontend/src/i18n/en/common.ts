export const common = {
  meta: {
    title: 'Kasper: dependency watch for every push',
    description:
      'Kasper watches the packages, images and runtimes your repositories use, and emails you when any of them becomes vulnerable or reaches end-of-life.',
  },
  language: {
    label: 'Language: {{language}}',
    menu: 'Choose language',
    names: {
      en: 'English',
      de: 'Deutsch',
    },
  },
  colorMode: {
    toLight: 'Switch to light mode',
    toDark: 'Switch to dark mode',
  },
  actions: {
    cancel: 'Cancel',
    retry: 'Retry',
    tryAgain: 'Try again',
  },
  loading: 'Loading…',
  unknown: 'Unknown',
  time: {
    never: 'Never',
    neverLower: 'never',
    justNow: 'just now',
  },
  copy: {
    copy: 'Copy',
    copied: 'Copied',
    toClipboard: 'Copy to clipboard',
    failed: 'Copy failed, select the text instead',
    code: 'Copy code',
  },
  code: {
    shell: 'shell',
    label: 'Code',
    labelTitled: 'Code: {{title}}',
    loading: 'Loading code',
    loadingTitled: 'Loading {{title}}',
  },
  queryError: 'Could not load {{what}}.',
  errors: {
    generic: 'Something went wrong. Try again.',
    tooManyAttempts: 'Too many attempts. Wait a minute and try again.',
    server: 'Kasper is having trouble right now. Try again in a moment.',
    network: 'Could not reach Kasper. Check your connection.',
  },
  severity: {
    CRITICAL: 'Critical',
    HIGH: 'High',
    MODERATE: 'Moderate',
    LOW: 'Low',
    unrated: 'Unrated',
  },
  findings: {
    none: 'No findings',
    endOfLife: 'End of life',
    vulnerable: '{{n}} vulnerable',
    vulnerableHighest: '{{n}} vulnerable, highest {{severity}}',
    eolCount: '{{n}} end of life',
    advisory_one: '{{count}} advisory',
    advisory_other: '{{count}} advisories',
  },
  kinds: {
    package: 'Package',
    containerImage: 'Container image',
    runtime: 'Runtime',
  },
  notificationModes: {
    EVERY_SCAN: 'Every push',
    FINDINGS_ONLY: 'Only when there are findings',
    DAILY_DIGEST: 'Daily digest',
    OFF: 'Off',
  },
} as const;
