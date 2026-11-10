import '@testing-library/jest-dom/vitest';
import { cleanup, configure } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, beforeEach, vi } from 'vitest';
import { changeLanguage, DEFAULT_LANGUAGE } from '../i18n';
import { resetMockBackend, server } from './server';

// Lazy route chunks and MUI transitions make the first render of a page slower than the 1s default.
configure({ asyncUtilTimeout: 5000 });

// jsdom has no matchMedia; MUI's color scheme handling needs it.
if (!window.matchMedia) {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: vi.fn().mockImplementation((query: string) => ({
      matches: false,
      media: query,
      onchange: null,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      dispatchEvent: vi.fn(),
    })),
  });
}

function clearCookies() {
  for (const part of document.cookie.split(';')) {
    const name = part.split('=')[0]?.trim();
    if (name) document.cookie = `${name}=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/`;
  }
}

beforeAll(() => {
  server.listen({ onUnhandledFrame: 'error' });
  // Node's fetch rejects relative URLs; resolve them against the jsdom origin like a browser would.
  const interceptedFetch = globalThis.fetch;
  globalThis.fetch = (input, init) =>
    interceptedFetch(typeof input === 'string' && input.startsWith('/') ? new URL(input, window.location.origin) : input, init);
});
beforeEach(() => {
  resetMockBackend();
  clearCookies();
  vi.spyOn(console, 'info').mockImplementation(() => undefined);
});
afterEach(async () => {
  cleanup();
  server.resetHandlers();
  await changeLanguage(DEFAULT_LANGUAGE);
  localStorage.clear();
});
afterAll(() => server.close());
