import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderApp } from '../test/render';
import { resetMockBackend } from '../test/server';
import { i18n, LANGUAGE_STORAGE_KEY, readStoredLanguage } from './index';

async function switchTo(name: 'English' | 'Deutsch', currentLabel: string) {
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: currentLabel }));
  const menu = await screen.findByRole('menu');
  await user.click(within(menu).getByRole('menuitemradio', { name }));
}

describe('language switcher', () => {
  it('starts in English and shows the current language', async () => {
    renderApp('/');
    const button = await screen.findByRole('button', { name: 'Language: English' });
    expect(button).toHaveTextContent('EN');
    expect(within(button).getByRole('img', { name: 'English' })).toBeInTheDocument();
    expect(document.documentElement.lang).toBe('en');
    expect(screen.getAllByRole('link', { name: 'Create account' }).length).toBeGreaterThan(0);
  });

  it('switches the landing page to German, sets lang and the title, and persists the choice', async () => {
    renderApp('/');
    await switchTo('Deutsch', 'Language: English');

    const button = await screen.findByRole('button', { name: 'Sprache: Deutsch' });
    expect(button).toHaveTextContent('DE');
    expect(within(button).getByRole('img', { name: 'Deutsch' })).toBeInTheDocument();
    expect(screen.getAllByRole('link', { name: 'Konto erstellen' }).length).toBeGreaterThan(0);
    expect(screen.getByRole('heading', { name: 'Fünf Minuten, einmal pro Repository' })).toBeInTheDocument();
    expect(document.documentElement.lang).toBe('de');
    expect(document.title).toBe('Kasper: der Dependency-Wächter, der nie Feierabend macht');
    expect(localStorage.getItem(LANGUAGE_STORAGE_KEY)).toBe('de');
  });

  it('marks the current language in the menu and switches back to English', async () => {
    const user = userEvent.setup();
    renderApp('/login');
    await switchTo('Deutsch', 'Language: English');
    expect(await screen.findByRole('heading', { name: 'Anmelden' })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Sprache: Deutsch' }));
    const menu = await screen.findByRole('menu');
    expect(within(menu).getByRole('menuitemradio', { name: 'Deutsch' })).toHaveAttribute('aria-checked', 'true');
    expect(within(menu).getByRole('menuitemradio', { name: 'English' })).toHaveAttribute('aria-checked', 'false');
    await user.click(within(menu).getByRole('menuitemradio', { name: 'English' }));

    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument();
    expect(document.documentElement.lang).toBe('en');
    expect(localStorage.getItem(LANGUAGE_STORAGE_KEY)).toBe('en');
  });

  it('translates the logged-in app', async () => {
    resetMockBackend({ loggedIn: true });
    renderApp('/app/repos/1');
    await switchTo('Deutsch', 'Language: English');
    expect(await screen.findByRole('table', { name: 'Technologien' })).toBeInTheDocument();
    expect(screen.getByRole('navigation', { name: 'Hauptnavigation' })).toBeInTheDocument();
    expect(i18n.resolvedLanguage).toBe('de');
  });
});

describe('stored language', () => {
  it('defaults to English and ignores the browser language', () => {
    vi.spyOn(navigator, 'language', 'get').mockReturnValue('de-DE');
    vi.spyOn(navigator, 'languages', 'get').mockReturnValue(['de-DE', 'de']);
    expect(readStoredLanguage()).toBe('en');
  });

  it('reads a stored choice and ignores unknown values', () => {
    localStorage.setItem(LANGUAGE_STORAGE_KEY, 'de');
    expect(readStoredLanguage()).toBe('de');
    localStorage.setItem(LANGUAGE_STORAGE_KEY, 'fr');
    expect(readStoredLanguage()).toBe('en');
  });

  it('falls back to English when storage is unavailable', () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('blocked');
    });
    expect(readStoredLanguage()).toBe('en');
  });
});
