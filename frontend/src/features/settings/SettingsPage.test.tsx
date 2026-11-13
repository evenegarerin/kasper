import { act, screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { changeLanguage } from '../../i18n';
import { renderApp } from '../../test/render';
import { mockBackend, resetMockBackend, server } from '../../test/server';

beforeEach(() => resetMockBackend({ loggedIn: true }));
afterEach(() => vi.restoreAllMocks());

const sectionHeading = (name: string) => screen.queryByRole('heading', { level: 2, name });

function emulateDesktopViewport() {
  vi.spyOn(window, 'matchMedia').mockImplementation(
    (query: string) =>
      ({
        matches: query.includes('min-width'),
        media: query,
        onchange: null,
        addListener: vi.fn(),
        removeListener: vi.fn(),
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
        dispatchEvent: vi.fn(),
      }) as unknown as MediaQueryList,
  );
}

describe('settings sections', () => {
  it('shows only the first section by default', async () => {
    renderApp('/app/settings');
    expect(await screen.findByRole('heading', { level: 2, name: 'API tokens' })).toBeInTheDocument();
    expect(sectionHeading('Notifications')).not.toBeInTheDocument();
    expect(sectionHeading('Account')).not.toBeInTheDocument();
    expect(sectionHeading('Email addresses')).not.toBeInTheDocument();
  });

  it('switches sections with the tabs on small screens and keeps the choice in the URL', async () => {
    const user = userEvent.setup();
    const { router } = renderApp('/app/settings');
    const tabs = await screen.findByRole('tablist', { name: 'Settings sections' });

    await user.click(within(tabs).getByRole('tab', { name: 'Notifications' }));

    expect(await screen.findByRole('heading', { level: 2, name: 'Notifications' })).toBeInTheDocument();
    expect(sectionHeading('API tokens')).not.toBeInTheDocument();
    expect(router.state.location.search).toBe('?section=notifications');
    expect(within(tabs).getByRole('tab', { name: 'Notifications' })).toHaveAttribute('aria-selected', 'true');
  });

  it('links each tab to the section panel', async () => {
    renderApp('/app/settings?section=emails');
    const tab = await screen.findByRole('tab', { name: 'Email addresses' });
    expect(tab).toHaveAttribute('id', 'settings-tab-emails');
    expect(tab).toHaveAttribute('aria-controls', 'settings-panel');
    const panel = screen.getByRole('tabpanel', { name: 'Email addresses' });
    expect(panel).toHaveAttribute('id', 'settings-panel');
    expect(await within(panel).findByRole('heading', { level: 2, name: 'Email addresses' })).toBeInTheDocument();
  });

  it('opens the section named in the URL', async () => {
    renderApp('/app/settings?section=account');
    expect(await screen.findByRole('heading', { level: 2, name: 'Account' })).toBeInTheDocument();
    expect(sectionHeading('API tokens')).not.toBeInTheDocument();
  });

  it('falls back to the first section for an unknown section', async () => {
    renderApp('/app/settings?section=nope');
    expect(await screen.findByRole('heading', { level: 2, name: 'API tokens' })).toBeInTheDocument();
  });

  it('switches sections with the side navigation on large screens', async () => {
    emulateDesktopViewport();
    const user = userEvent.setup();
    const { router } = renderApp('/app/settings');
    const nav = await screen.findByRole('navigation', { name: 'Settings sections' });
    expect(screen.queryByRole('tablist')).not.toBeInTheDocument();
    expect(within(nav).getByRole('link', { name: 'API tokens' })).toHaveAttribute('aria-current', 'page');

    await user.click(within(nav).getByRole('link', { name: 'Email addresses' }));

    expect(await screen.findByRole('heading', { level: 2, name: 'Email addresses' })).toBeInTheDocument();
    expect(router.state.location.search).toBe('?section=emails');
    expect(within(nav).getByRole('link', { name: 'Email addresses' })).toHaveAttribute('aria-current', 'page');
  });
});

describe('settings search', () => {
  it('finds a setting by its description and jumps to it', async () => {
    const user = userEvent.setup();
    const { router } = renderApp('/app/settings');
    const search = await screen.findByRole('combobox', { name: 'Search settings' });

    await user.type(search, 'independent');
    const listbox = await screen.findByRole('listbox');
    const options = within(listbox).getAllByRole('option');
    expect(options).toHaveLength(1);
    expect(options[0]).toHaveTextContent('Email language');

    await user.click(options[0]!);

    expect(await screen.findByRole('heading', { level: 2, name: 'Notifications' })).toBeInTheDocument();
    expect(router.state.location.search).toBe('?section=notifications');
    const target = document.getElementById('setting-notifications-mail-language');
    await waitFor(() => expect(target).toHaveAttribute('data-highlighted', 'true'));
    expect(within(target!).getByRole('combobox')).toHaveFocus();
    expect(search).toHaveValue('');
  });

  it('jumps to a setting that appears after its section loads', async () => {
    const user = userEvent.setup();
    renderApp('/app/settings');
    await user.type(await screen.findByRole('combobox', { name: 'Search settings' }), 'overrides');
    await user.keyboard('{Enter}');

    await waitFor(() => expect(document.getElementById('setting-notifications-overrides')).toHaveAttribute('data-highlighted', 'true'));
  });

  it('drops a pending jump when another section opens before the target appears', async () => {
    let releaseSettings: () => void = () => undefined;
    const settingsHeld = new Promise<void>((resolve) => {
      releaseSettings = resolve;
    });
    server.use(
      http.get('/api/notification-settings', async () => {
        await settingsHeld;
        return HttpResponse.json(mockBackend.state.notificationSettings);
      }),
    );
    const user = userEvent.setup();
    const { router } = renderApp('/app/settings');
    await user.type(await screen.findByRole('combobox', { name: 'Search settings' }), 'overrides');
    await user.keyboard('{Enter}');
    expect(await screen.findByRole('heading', { level: 2, name: 'Notifications' })).toBeInTheDocument();

    await act(() => router.navigate('/app/settings?section=account'));
    expect(await screen.findByRole('heading', { level: 2, name: 'Account' })).toBeInTheDocument();
    await act(() => router.navigate('/app/settings?section=notifications'));
    releaseSettings();

    const target = await waitFor(() => {
      const element = document.getElementById('setting-notifications-overrides');
      expect(element).not.toBeNull();
      return element!;
    });
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(target).not.toHaveAttribute('data-highlighted');
    expect(target).not.toContainElement(document.activeElement as HTMLElement);
  });

  it('matches several words across title and section', async () => {
    const user = userEvent.setup();
    renderApp('/app/settings');
    await user.type(await screen.findByRole('combobox', { name: 'Search settings' }), 'account delete');
    const options = within(await screen.findByRole('listbox')).getAllByRole('option');
    expect(options.map((o) => o.textContent)).toEqual([expect.stringContaining('Delete account')]);
  });

  it('says so when nothing matches', async () => {
    const user = userEvent.setup();
    renderApp('/app/settings');
    await user.type(await screen.findByRole('combobox', { name: 'Search settings' }), 'zzzz');
    expect(await screen.findByText('No matching settings')).toBeInTheDocument();
  });

  it('searches in the current language', async () => {
    await changeLanguage('de');
    const user = userEvent.setup();
    renderApp('/app/settings');
    await user.type(await screen.findByRole('combobox', { name: 'Einstellungen durchsuchen' }), 'loschen');
    const options = within(await screen.findByRole('listbox')).getAllByRole('option');
    expect(options.map((o) => o.textContent)).toContainEqual(expect.stringContaining('Konto löschen'));
  });
});
