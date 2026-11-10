import type { en } from './en';

export type TranslationShape<T> = { [K in keyof T]: T[K] extends string ? string : TranslationShape<T[K]> };

export type Translations = TranslationShape<typeof en>;
