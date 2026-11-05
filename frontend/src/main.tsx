import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { createBrowserRouter } from 'react-router';
import { refreshCsrf } from './api/client';
import { App } from './App';
import { config } from './config';
import { createQueryClient } from './queryClient';
import { routes } from './routes';

async function bootstrap() {
  // The literal DEV guard lets Rollup remove the dynamic import (and the MSW chunk) from production builds.
  if (import.meta.env.DEV && config.useMocks) {
    const { startMockWorker } = await import('./mocks/browser');
    await startMockWorker();
  }
  // Prime the CSRF cookie. Failure is not fatal: writes retry it lazily.
  await refreshCsrf().catch(() => undefined);

  const queryClient = createQueryClient();
  const router = createBrowserRouter(routes);
  createRoot(document.getElementById('root')!).render(
    <StrictMode>
      <App router={router} queryClient={queryClient} />
    </StrictMode>,
  );
}

void bootstrap();
