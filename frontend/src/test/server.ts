import { setupServer } from 'msw/node';
import { createHandlers, type MockServerState } from '../mocks/handlers';
import { createSeedState } from '../mocks/seed';

/** Mutable mock backend state shared by the test server; reset before each test. */
export const mockBackend: MockServerState = { state: createSeedState() };

export const server = setupServer(...createHandlers(mockBackend));

export function resetMockBackend({ loggedIn = false }: { loggedIn?: boolean } = {}) {
  mockBackend.state = createSeedState();
  if (loggedIn) mockBackend.state.sessionUserId = 1;
}
