import type { Translations } from '../types';

export const app: Translations['app'] = {
  nav: {
    main: 'Hauptnavigation',
    open: 'Navigation öffnen',
    repositories: 'Repositories',
    settings: 'Einstellungen',
  },
  home: 'Kasper, Repositories',
  account: {
    menu: 'Kontomenü',
    signedInAs: 'Angemeldet als',
    settings: 'Einstellungen',
    logout: 'Abmelden',
  },
  loadingAccount: 'Dein Konto wird geladen',
  loadingPage: 'Seite wird geladen',
  yourAccount: 'dein Konto',
  skipToContent: 'Zum Inhalt springen',
  notFound: {
    title: 'Seite nicht gefunden',
    body: 'Vielleicht ist die Adresse falsch geschrieben, oder die Seite wurde entfernt.',
    home: 'Zur Startseite',
  },
  crashed: {
    title: 'Diese Seite ist abgestürzt',
    body: 'Lade die Seite neu. Wenn das immer wieder passiert, sag uns, was du angeklickt hast.',
    reload: 'Neu laden',
    home: 'Startseite',
  },
};
