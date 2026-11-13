import type { ParseKeys, TFunction } from 'i18next';

export const SETTINGS_SECTIONS = ['tokens', 'emails', 'notifications', 'account'] as const;

export type SettingsSectionId = (typeof SETTINGS_SECTIONS)[number];

export const DEFAULT_SECTION: SettingsSectionId = 'tokens';

export const SECTION_PARAM = 'section';

export function isSettingsSection(value: string | null): value is SettingsSectionId {
  return (SETTINGS_SECTIONS as readonly (string | null)[]).includes(value);
}

type SettingsKey = ParseKeys<'translation'>;

export interface SettingsEntry {
  id: string;
  section: SettingsSectionId;
  titleKey: SettingsKey;
  descriptionKeys: SettingsKey[];
  values?: Record<string, string>;
}

export const SETTINGS_INDEX: readonly SettingsEntry[] = [
  {
    id: 'tokens-list',
    section: 'tokens',
    titleKey: 'settings.sections.tokens',
    descriptionKeys: ['settings.tokens.description'],
    values: { key: 'kasper.token' },
  },
  {
    id: 'tokens-create',
    section: 'tokens',
    titleKey: 'settings.tokens.create',
    descriptionKeys: ['settings.tokens.dialog.intro'],
  },
  {
    id: 'emails-list',
    section: 'emails',
    titleKey: 'settings.sections.emails',
    descriptionKeys: ['settings.emails.description'],
    values: { key: 'git config user.email' },
  },
  {
    id: 'emails-add',
    section: 'emails',
    titleKey: 'settings.emails.add',
    descriptionKeys: ['settings.emails.addHelp'],
  },
  {
    id: 'notifications-mail-language',
    section: 'notifications',
    titleKey: 'settings.mailLanguage.label',
    descriptionKeys: ['settings.mailLanguage.help'],
  },
  {
    id: 'notifications-default',
    section: 'notifications',
    titleKey: 'settings.notifications.defaultLabel',
    descriptionKeys: ['settings.notifications.description', 'settings.notifications.defaultHelp.ON', 'settings.notifications.defaultHelp.OFF'],
  },
  {
    id: 'notifications-overrides',
    section: 'notifications',
    titleKey: 'settings.notifications.overridesTitle',
    descriptionKeys: ['settings.notifications.overridesHelp'],
  },
  {
    id: 'account-export',
    section: 'account',
    titleKey: 'settings.account.export.title',
    descriptionKeys: ['settings.account.export.body'],
  },
  {
    id: 'account-delete',
    section: 'account',
    titleKey: 'settings.account.delete.heading',
    descriptionKeys: ['settings.account.delete.body'],
  },
];

export function settingTargetId(id: string): string {
  return `setting-${id}`;
}

export interface ResolvedSetting {
  entry: SettingsEntry;
  title: string;
  description: string;
  sectionTitle: string;
  haystack: string;
}

export function normalizeSearch(text: string): string {
  return text.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLocaleLowerCase();
}

type Translate = (key: SettingsKey, options?: Record<string, string>) => string;

export function resolveSettings(t: TFunction): ResolvedSetting[] {
  const translate = t as unknown as Translate;
  return SETTINGS_INDEX.map((entry) => {
    const title = translate(entry.titleKey, entry.values);
    const descriptions = entry.descriptionKeys.map((key) => translate(key, entry.values));
    const sectionTitle = t(`settings.sections.${entry.section}`);
    return {
      entry,
      title,
      description: descriptions[0] ?? '',
      sectionTitle,
      haystack: normalizeSearch([title, sectionTitle, ...descriptions].join(' ')),
    };
  });
}

export function searchSettings(settings: ResolvedSetting[], query: string): ResolvedSetting[] {
  const terms = normalizeSearch(query).split(/\s+/).filter(Boolean);
  if (terms.length === 0) return settings;
  return settings.filter((setting) => terms.every((term) => setting.haystack.includes(term)));
}
