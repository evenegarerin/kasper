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
    repositories: 'Repositories',
    settings: 'Einstellungen',
    logout: 'Abmelden',
  },
  loadingAccount: 'Dein Konto wird geladen',
  loadingPage: 'Seite wird geladen',
  yourAccount: 'dein Konto',
  skipToContent: 'Zum Inhalt springen',
  notFound: {
    title: 'Seite nicht gefunden',
    body: 'Vielleicht ein Tippfehler in der Adresse, oder die Seite gibt es nicht mehr.',
    home: 'Zur Startseite',
  },
  crashed: {
    title: 'Diese Seite ist abgestürzt',
    body: 'Lade die Seite neu. Passiert das öfter, sag uns, worauf du geklickt hast.',
    reload: 'Neu laden',
    home: 'Startseite',
  },
};
