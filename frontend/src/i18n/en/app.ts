export const app = {
  nav: {
    main: 'Main',
    open: 'Open navigation',
    repositories: 'Repositories',
    settings: 'Settings',
  },
  home: 'Kasper, repositories',
  account: {
    menu: 'Account menu',
    signedInAs: 'Signed in as',
    repositories: 'Repositories',
    settings: 'Settings',
    logout: 'Log out',
  },
  loadingAccount: 'Loading your account',
  loadingPage: 'Loading page',
  yourAccount: 'your account',
  skipToContent: 'Skip to content',
  notFound: {
    title: 'Page not found',
    body: 'The address may be mistyped, or the page was removed.',
    home: 'Go to the home page',
  },
  crashed: {
    title: 'This page crashed',
    body: 'Reload the page. If it keeps happening, let us know what you clicked.',
    reload: 'Reload',
    home: 'Home',
  },
} as const;
