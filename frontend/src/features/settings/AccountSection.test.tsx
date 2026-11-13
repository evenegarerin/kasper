import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { renderApp } from '../../test/render';
import { mockBackend, resetMockBackend, server } from '../../test/server';
import { DEMO_PASSWORD } from '../../mocks/seed';

beforeEach(() => resetMockBackend({ loggedIn: true }));
afterEach(() => {
  vi.restoreAllMocks();
  server.events.removeAllListeners();
});

const countRequests = (method: string, path: string) => {
  const seen = { count: 0 };
  server.events.on('request:start', ({ request }) => {
    if (request.method === method && new URL(request.url).pathname === path) seen.count++;
  });
  return seen;
};

async function openDeleteDialog(user: ReturnType<typeof userEvent.setup>) {
  const section = await screen.findByRole('region', { name: 'Account' });
  await user.click(within(section).getByRole('button', { name: 'Delete account…' }));
  return screen.findByRole('dialog', { name: 'Delete your account?' });
}

describe('deleting the account', () => {
  it('deletes the account with the right password, clears the session and lands on the home page', async () => {
    const user = userEvent.setup();
    const { router, queryClient } = renderApp('/app/settings?section=account');
    const dialog = await openDeleteDialog(user);
    expect(within(dialog).getByText(/can’t be undone/i)).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: 'Delete account' })).toBeDisabled();

    await user.type(within(dialog).getByLabelText(/password/i, { selector: 'input' }), DEMO_PASSWORD);
    await user.click(within(dialog).getByRole('button', { name: 'Delete account' }));

    expect(await screen.findByText('Your account was deleted.')).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/');
    expect(mockBackend.state.users.some((u) => u.id === 1)).toBe(false);
    expect(mockBackend.state.sessionUserId).toBeNull();
    expect(queryClient.getQueryData(['me'])).toBeUndefined();
  });

  it('shows a field error for a wrong password and keeps the account', async () => {
    const user = userEvent.setup();
    const deletes = countRequests('DELETE', '/api/me');
    renderApp('/app/settings?section=account');
    const dialog = await openDeleteDialog(user);
    const field = within(dialog).getByLabelText(/password/i, { selector: 'input' });

    await user.type(field, 'not my password');
    await user.click(within(dialog).getByRole('button', { name: 'Delete account' }));

    await waitFor(() => expect(field).toHaveAttribute('aria-invalid', 'true'));
    expect(field).toHaveAccessibleDescription('Wrong password');
    expect(deletes.count).toBe(1);
    expect(mockBackend.state.users.some((u) => u.id === 1)).toBe(true);
    expect(screen.getByRole('dialog', { name: 'Delete your account?' })).toBeInTheDocument();

    await user.type(field, 'x');
    expect(field).toHaveAttribute('aria-invalid', 'false');
  });
});

describe('exporting data', () => {
  it('downloads the export as kasper-export.json', async () => {
    const user = userEvent.setup();
    const createObjectURL = vi.fn((blob: Blob) => {
      void blob;
      return 'blob:kasper-export';
    });
    const revokeObjectURL = vi.fn();
    Object.assign(URL, { createObjectURL, revokeObjectURL });
    const clicked: HTMLAnchorElement[] = [];
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      clicked.push(this);
    });

    renderApp('/app/settings?section=account');
    const section = await screen.findByRole('region', { name: 'Account' });
    await user.click(within(section).getByRole('button', { name: 'Download data' }));

    await waitFor(() => expect(clicked).toHaveLength(1));
    expect(clicked[0]).toHaveAttribute('download', 'kasper-export.json');
    expect(clicked[0]).toHaveAttribute('href', 'blob:kasper-export');
    const blob = createObjectURL.mock.calls[0]![0];
    const exported = JSON.parse(await blob.text()) as { account: { email: string }; repos: unknown[] };
    expect(exported.account.email).toBe('demo@kasper.dev');
    expect(exported.repos.length).toBeGreaterThan(0);
    await waitFor(() => expect(revokeObjectURL).toHaveBeenCalledWith('blob:kasper-export'));
    expect(within(section).getByRole('button', { name: 'Download data' })).toBeEnabled();
  });

  it('shows an error when the export fails', async () => {
    const user = userEvent.setup();
    server.use(http.get('/api/me/export', () => HttpResponse.json({ error: 'boom' }, { status: 500 })));
    renderApp('/app/settings?section=account');
    const section = await screen.findByRole('region', { name: 'Account' });
    await user.click(within(section).getByRole('button', { name: 'Download data' }));
    expect(await within(section).findByRole('alert')).toHaveTextContent(/having trouble/i);
  });
});
