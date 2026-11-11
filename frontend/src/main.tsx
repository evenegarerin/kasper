import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { createBrowserRouter } from 'react-router';
import { refreshCsrf } from './api/client';
import { App } from './App';
import { config } from './config';
import { createQueryClient } from './queryClient';
import { routes } from './routes';

async function bootstrap() {
  if (import.meta.env.DEV && config.useMocks) {
    const { startMockWorker } = await import('./mocks/browser');
    await startMockWorker();
  }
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
