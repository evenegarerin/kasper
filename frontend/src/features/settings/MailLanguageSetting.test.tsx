import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';
import { i18n } from '../../i18n';
import { renderApp } from '../../test/render';
import { mockBackend, resetMockBackend, server } from '../../test/server';

beforeEach(() => resetMockBackend({ loggedIn: true }));

const demoUser = () => mockBackend.state.users.find((u) => u.id === 1)!;

async function chooseMailLanguage(currentName: string | RegExp, option: string) {
  const user = userEvent.setup();
  await user.click(await screen.findByRole('combobox', { name: currentName }));
  await user.click(within(await screen.findByRole('listbox')).getByRole('option', { name: option }));
}

describe('email language setting', () => {
  it('shows the saved value with its help text', async () => {
    demoUser().mailLanguage = 'de';
    renderApp('/app/settings?section=notifications');
    const select = await screen.findByRole('combobox', { name: 'Email language' });
    expect(select).toHaveTextContent('Deutsch');
    expect(select).toHaveAccessibleDescription('Applies to all emails Kasper sends you. Independent of the language shown here.');
  });

  it('saves on change and confirms it', async () => {
    renderApp('/app/settings?section=notifications');
    expect(await screen.findByRole('combobox', { name: 'Email language' })).toHaveTextContent('English');
    await chooseMailLanguage('Email language', 'Deutsch');

    expect(await screen.findByText('Email language saved.')).toBeInTheDocument();
    expect(demoUser().mailLanguage).toBe('de');
    expect(screen.getByRole('combobox', { name: 'Email language' })).toHaveTextContent('Deutsch');
    expect(i18n.resolvedLanguage).toBe('en');
    expect(document.documentElement.lang).toBe('en');
  });

  it('shows an error and keeps the saved value when saving fails', async () => {
    server.use(
      http.put('/api/me/mail-language', () =>
        HttpResponse.json({ error: 'invalid_mail_language', message: 'Unsupported mail language.' }, { status: 400 }),
      ),
    );
    renderApp('/app/settings?section=notifications');
    await chooseMailLanguage('Email language', 'Deutsch');

    expect(await screen.findByText('Choose English or Deutsch as the email language.')).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Email language' })).toHaveTextContent('English');
    expect(demoUser().mailLanguage).toBe('en');
  });

  it('shows a translated message instead of the server text for other errors', async () => {
    server.use(
      http.put('/api/me/mail-language', () => HttpResponse.json({ error: 'conflict', message: 'Try again later.' }, { status: 409 })),
    );
    renderApp('/app/settings?section=notifications');
    await chooseMailLanguage('Email language', 'Deutsch');
    expect(await screen.findByText(i18n.t('settings.mailLanguage.saveFailed'))).toBeInTheDocument();
    expect(screen.queryByText('Try again later.')).not.toBeInTheDocument();
  });

  it('is independent of the display language', async () => {
    const user = userEvent.setup();
    renderApp('/app/settings?section=notifications');
    await screen.findByRole('combobox', { name: 'Email language' });

    await user.click(screen.getByRole('button', { name: 'Language: English' }));
    await user.click(within(await screen.findByRole('menu')).getByRole('menuitemradio', { name: 'Deutsch' }));

    const select = await screen.findByRole('combobox', { name: 'E-Mail-Sprache' });
    expect(select).toHaveTextContent('English');
    expect(demoUser().mailLanguage).toBe('en');

    await chooseMailLanguage('E-Mail-Sprache', 'Deutsch');
    expect(await screen.findByText('E-Mail-Sprache gespeichert.')).toBeInTheDocument();
    expect(within(screen.getByRole('alert')).getByRole('button', { name: 'Schließen' })).toBeInTheDocument();
    expect(demoUser().mailLanguage).toBe('de');

    await user.click(screen.getByRole('button', { name: 'Sprache: Deutsch' }));
    await user.click(within(await screen.findByRole('menu')).getByRole('menuitemradio', { name: 'English' }));
    await waitFor(() => expect(screen.getByRole('combobox', { name: 'Email language' })).toHaveTextContent('Deutsch'));
    expect(demoUser().mailLanguage).toBe('de');
  });
});
