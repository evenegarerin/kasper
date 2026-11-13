import { act, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { renderApp } from '../../test/render';

function deferredFonts() {
  let resolve: () => void = () => undefined;
  const ready = new Promise<void>((r) => {
    resolve = r;
  });
  Object.defineProperty(document, 'fonts', { configurable: true, value: { status: 'loading', ready } });
  return () => resolve();
}

describe('landing page hash scrolling', () => {
  const scrollIntoView = vi.fn();

  beforeEach(() => {
    scrollIntoView.mockReset();
    Element.prototype.scrollIntoView = scrollIntoView;
  });

  afterEach(() => {
    Reflect.deleteProperty(Element.prototype, 'scrollIntoView');
    Reflect.deleteProperty(document, 'fonts');
  });

  it('renders the landing page for a malformed hash', async () => {
    renderApp('/#%');

    expect(await screen.findByRole('heading', { level: 1 })).toBeInTheDocument();
    expect(screen.getByRole('banner')).toBeInTheDocument();
  });

  it('scrolls to the hash target without document.fonts', async () => {
    renderApp('/#setup');

    await waitFor(() => expect(scrollIntoView).toHaveBeenCalled());
    expect(scrollIntoView.mock.contexts[0]).toHaveProperty('id', 'setup');
  });

  it('scrolls to the hash target again once the fonts are ready', async () => {
    const fontsLoaded = deferredFonts();
    renderApp('/#setup');
    await waitFor(() => expect(scrollIntoView).toHaveBeenCalledTimes(1));

    await act(async () => fontsLoaded());

    expect(scrollIntoView).toHaveBeenCalledTimes(2);
    expect(scrollIntoView.mock.contexts[1]).toHaveProperty('id', 'setup');
  });

  it('does not scroll again after fonts load when the user scrolled meanwhile', async () => {
    const fontsLoaded = deferredFonts();
    renderApp('/#setup');
    await waitFor(() => expect(scrollIntoView).toHaveBeenCalledTimes(1));

    fireEvent.wheel(window);
    await act(async () => fontsLoaded());

    expect(scrollIntoView).toHaveBeenCalledTimes(1);
  });

  it('does not scroll after fonts load once the page is unmounted', async () => {
    const fontsLoaded = deferredFonts();
    const { unmount } = renderApp('/#setup');
    await waitFor(() => expect(scrollIntoView).toHaveBeenCalledTimes(1));

    unmount();
    await act(async () => fontsLoaded());

    expect(scrollIntoView).toHaveBeenCalledTimes(1);
  });
});
