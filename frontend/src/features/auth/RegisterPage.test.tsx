import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { renderApp } from '../../test/render';
import { mockBackend } from '../../test/server';

const PASSWORD = 'long enough passphrase';

describe('register', () => {
  it('requires 12 characters and then asks to check the inbox', async () => {
    const user = userEvent.setup();
    renderApp('/register');
    await user.type(screen.getByLabelText(/email/i), 'new@example.org');
    await user.type(screen.getByLabelText(/^password/i), 'short');
    await user.click(screen.getByRole('button', { name: 'Create account' }));
    expect(screen.getByText(/use at least 12 characters/i)).toBeInTheDocument();

    await user.type(screen.getByLabelText(/^password/i), ' but now long enough');
    await user.click(screen.getByRole('button', { name: 'Create account' }));
    expect(await screen.findByRole('heading', { name: 'Check your inbox' })).toBeInTheDocument();
    expect(screen.getByText('new@example.org')).toBeInTheDocument();
  });

  it('flags an address without a domain before sending anything', async () => {
    const user = userEvent.setup();
    const usersBefore = mockBackend.state.users.length;
    renderApp('/register');
    await user.type(screen.getByLabelText(/email/i), 'new@example');
    await user.type(screen.getByLabelText(/^password/i), PASSWORD);
    await user.click(screen.getByRole('button', { name: 'Create account' }));

    expect(screen.getByLabelText(/email/i)).toHaveAccessibleDescription('Please enter a valid email address.');
    expect(screen.getByLabelText(/email/i)).toHaveAttribute('aria-invalid', 'true');
    expect(mockBackend.state.users).toHaveLength(usersBefore);
  });

  it('shows the server’s email rejection on the field and clears it on edit', async () => {
    const user = userEvent.setup();
    renderApp('/register');
    const email = screen.getByLabelText(/email/i);
    await user.type(email, 'new@example.test');
    await user.type(screen.getByLabelText(/^password/i), PASSWORD);
    await user.click(screen.getByRole('button', { name: 'Create account' }));

    expect(await screen.findByText('Please enter a valid email address.')).toBeInTheDocument();
    expect(email).toHaveAttribute('aria-invalid', 'true');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.queryByText(/well-formed/)).not.toBeInTheDocument();

    await user.clear(email);
    await user.type(email, 'new@example.org');
    expect(email).toHaveAttribute('aria-invalid', 'false');
    expect(screen.queryByText('Please enter a valid email address.')).not.toBeInTheDocument();
  });
});
