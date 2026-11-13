import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it } from 'vitest';
import { changeLanguage } from '../../i18n';
import { renderApp } from '../../test/render';
import { mockBackend, resetMockBackend } from '../../test/server';

beforeEach(() => resetMockBackend({ loggedIn: true }));

const demoUser = () => mockBackend.state.users.find((u) => u.id === 1)!;

describe('adding an email address', () => {
  it('adds a valid address and confirms it', async () => {
    const user = userEvent.setup();
    renderApp('/app/settings?section=emails');
    await user.type(await screen.findByLabelText('Add an email address'), 'second@example.org');
    await user.click(screen.getByRole('button', { name: 'Add address' }));

    expect(await screen.findByText('We sent a verification link to second@example.org.')).toBeInTheDocument();
    expect(demoUser().emails.map((e) => e.email)).toContain('second@example.org');
  });

  it('flags an obviously broken address without calling the server', async () => {
    const user = userEvent.setup();
    const before = demoUser().emails.length;
    renderApp('/app/settings?section=emails');
    const field = await screen.findByLabelText('Add an email address');
    await user.type(field, 'not-an-address');
    await user.click(screen.getByRole('button', { name: 'Add address' }));

    expect(field).toHaveAccessibleDescription('Please enter a valid email address.');
    expect(field).toHaveAttribute('aria-invalid', 'true');
    expect(demoUser().emails).toHaveLength(before);

    await user.type(field, '@example.org');
    expect(field).toHaveAttribute('aria-invalid', 'false');
  });

  it('shows the server’s email rejection as a field error, not a raw message', async () => {
    const user = userEvent.setup();
    renderApp('/app/settings?section=emails');
    const field = await screen.findByLabelText('Add an email address');
    await user.type(field, 'x@example.invalid');
    await user.click(screen.getByRole('button', { name: 'Add address' }));

    expect(await screen.findByText('Please enter a valid email address.')).toBeInTheDocument();
    expect(field).toHaveAttribute('aria-invalid', 'true');
    expect(screen.queryByText(/well-formed/)).not.toBeInTheDocument();
    expect(screen.queryByText('Could not add this address.')).not.toBeInTheDocument();
  });

  it('translates the field error', async () => {
    await changeLanguage('de');
    const user = userEvent.setup();
    renderApp('/app/settings?section=emails');
    const field = await screen.findByLabelText('E-Mail-Adresse hinzufügen');
    await user.type(field, 'x@example.test');
    await user.click(screen.getByRole('button', { name: 'Adresse hinzufügen' }));
    expect(await screen.findByText('Bitte gib eine gültige E-Mail-Adresse ein.')).toBeInTheDocument();
  });
});
