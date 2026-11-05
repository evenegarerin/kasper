import { setupWorker } from 'msw/browser';
import { createHandlers } from './handlers';
import { createSeedState, DEMO_EMAIL, DEMO_PASSWORD, type MockState } from './seed';

const STORAGE_KEY = 'kasper-mock-state-v1';

function loadState(): MockState {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) return JSON.parse(raw) as MockState;
  } catch {
    // Corrupt or unavailable storage: fall back to fresh seed data.
  }
  return createSeedState();
}

/** Starts the MSW browser worker. State survives reloads via localStorage. */
export async function startMockWorker(): Promise<void> {
  const holder = { state: loadState() };
  const worker = setupWorker(
    ...createHandlers(holder, {
      latency: 350,
      onChange: (state) => localStorage.setItem(STORAGE_KEY, JSON.stringify(state)),
    }),
  );
  await worker.start({ onUnhandledFrame: 'bypass', quiet: true });
  console.info(
    `[kasper mocks] API mocks enabled. Log in as ${DEMO_EMAIL} / "${DEMO_PASSWORD}". ` +
      `Reset demo data with localStorage.removeItem('${STORAGE_KEY}').`,
  );
}

export { DEMO_EMAIL, DEMO_PASSWORD };
