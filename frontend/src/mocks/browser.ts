import { setupWorker } from 'msw/browser';
import { createHandlers } from './handlers';
import { createSeedState, DEMO_EMAIL, DEMO_PASSWORD, DEMO_UNSUBSCRIBE_TOKEN, type MockState } from './seed';

const STORAGE_KEY = 'kasper-mock-state-v1';

function loadState(): MockState {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) return JSON.parse(raw) as MockState;
  } catch {
    return createSeedState();
  }
  return createSeedState();
}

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
      `Unsubscribe page: ${location.origin}/unsubscribe?token=${DEMO_UNSUBSCRIBE_TOKEN}. ` +
      `Reset demo data with localStorage.removeItem('${STORAGE_KEY}').`,
  );
}

export { DEMO_EMAIL, DEMO_PASSWORD };
