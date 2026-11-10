import type { ReactNode } from 'react';
import { QueryClientProvider, type QueryClient } from '@tanstack/react-query';
import CssBaseline from '@mui/material/CssBaseline';
import { ThemeProvider } from '@mui/material/styles';
import { I18nextProvider, useTranslation } from 'react-i18next';
import { RouterProvider, type createBrowserRouter } from 'react-router';
import { NotifyProvider } from './components/Notify';
import { i18n } from './i18n';
import { theme, themeDe } from './theme/theme';

type Router = ReturnType<typeof createBrowserRouter>;

function LocalizedTheme({ children }: { children: ReactNode }) {
  const { i18n: instance } = useTranslation();
  return (
    <ThemeProvider theme={instance.resolvedLanguage === 'de' ? themeDe : theme} defaultMode="system">
      {children}
    </ThemeProvider>
  );
}

export function AppProviders({ queryClient, children }: { queryClient: QueryClient; children: ReactNode }) {
  return (
    <I18nextProvider i18n={i18n}>
      <LocalizedTheme>
        <CssBaseline enableColorScheme />
        <QueryClientProvider client={queryClient}>
          <NotifyProvider>{children}</NotifyProvider>
        </QueryClientProvider>
      </LocalizedTheme>
    </I18nextProvider>
  );
}

export function App({ router, queryClient }: { router: Router; queryClient: QueryClient }) {
  return (
    <AppProviders queryClient={queryClient}>
      <RouterProvider router={router} />
    </AppProviders>
  );
}
