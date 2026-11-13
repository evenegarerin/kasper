import { fireEvent, screen, waitFor, waitForElementToBeRemoved, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it } from 'vitest';
import { renderApp } from '../../test/render';
import { mockBackend, resetMockBackend, server } from '../../test/server';

beforeEach(() => resetMockBackend({ loggedIn: true }));

describe('API tokens', () => {
  it('shows a created token once, with the git config command', async () => {
    const user = userEvent.setup();
    renderApp('/app/settings');
    await screen.findByRole('table', { name: 'API tokens' });

    await user.click(screen.getByRole('button', { name: 'Create token' }));
    const dialog = await screen.findByRole('dialog', { name: 'Create an API token' });
    await user.type(within(dialog).getByLabelText(/name/i), 'CI runner');
    await user.click(within(dialog).getByRole('button', { name: 'Create token' }));

    const created = await screen.findByRole('dialog', { name: /token “CI runner” created/i });
    const secret = mockBackend.state.tokens.find((t) => t.name === 'CI runner')!.secret;
    expect(within(created).getByLabelText('New token')).toHaveTextContent(secret);
    expect(within(created).getByText(`git config --global kasper.token ${secret}`)).toBeInTheDocument();
    expect(within(created).getByRole('button', { name: 'Copy token' })).toBeInTheDocument();
    expect(within(created).getByText(/won’t be able to see this token again/i)).toBeInTheDocument();

    await user.click(within(created).getByRole('button', { name: 'I’ve copied it' }));
    await waitForElementToBeRemoved(() => screen.queryByRole('dialog'));
    const table = screen.getByRole('table', { name: 'API tokens' });
    expect(await within(table).findByText('CI runner')).toBeInTheDocument();
    expect(screen.queryByText(secret)).not.toBeInTheDocument();
  });

  it('deletes a token only after confirmation', async () => {
    const user = userEvent.setup();
    renderApp('/app/settings');
    const table = await screen.findByRole('table', { name: 'API tokens' });
    await user.click(within(table).getByRole('button', { name: 'Delete token Old desktop' }));
    const dialog = await screen.findByRole('dialog', { name: /delete token “old desktop”/i });
    await user.click(within(dialog).getByRole('button', { name: 'Cancel' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(within(table).getByText('Old desktop')).toBeInTheDocument();
    expect(mockBackend.state.tokens.some((t) => t.name === 'Old desktop')).toBe(true);

    await user.click(within(table).getByRole('button', { name: 'Delete token Old desktop' }));
    await user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Delete token' }));
    await waitFor(() => expect(screen.queryByText('Old desktop')).not.toBeInTheDocument());
    expect(mockBackend.state.tokens.some((t) => t.name === 'Old desktop')).toBe(false);
  });

  it('keeps the dialog open while the token is being created so the secret is not lost', async () => {
    let release: () => void = () => undefined;
    const gate = new Promise<void>((resolve) => {
      release = resolve;
    });
    server.use(
      http.post('/api/tokens', async () => {
        await gate;
        return HttpResponse.json({ id: 99, name: 'Slow', createdAt: new Date().toISOString(), token: 'ksp_slowsecret' }, { status: 201 });
      }),
    );
    const user = userEvent.setup();
    renderApp('/app/settings');
    await screen.findByRole('table', { name: 'API tokens' });

    await user.click(screen.getByRole('button', { name: 'Create token' }));
    const dialog = await screen.findByRole('dialog', { name: 'Create an API token' });
    await user.type(within(dialog).getByLabelText(/name/i), 'Slow');
    await user.click(within(dialog).getByRole('button', { name: 'Create token' }));
    await waitFor(() => expect(within(dialog).getByRole('button', { name: 'Cancel' })).toBeDisabled());

    fireEvent.keyDown(dialog, { key: 'Escape' });
    await user.click(document.querySelector<HTMLElement>('.MuiBackdrop-root')!);
    expect(screen.getByRole('dialog')).toBeInTheDocument();

    release();
    const created = await screen.findByRole('dialog', { name: /token “Slow” created/i });
    expect(within(created).getByLabelText('New token')).toHaveTextContent('ksp_slowsecret');
  });

  it('starts empty again after the dialog was closed', async () => {
    const user = userEvent.setup();
    renderApp('/app/settings');
    await screen.findByRole('table', { name: 'API tokens' });

    await user.click(screen.getByRole('button', { name: 'Create token' }));
    let dialog = await screen.findByRole('dialog', { name: 'Create an API token' });
    await user.type(within(dialog).getByLabelText(/name/i), 'Draft');
    await user.click(within(dialog).getByRole('button', { name: 'Cancel' }));
    await waitForElementToBeRemoved(() => screen.queryByRole('dialog'));

    await user.click(screen.getByRole('button', { name: 'Create token' }));
    dialog = await screen.findByRole('dialog', { name: 'Create an API token' });
    expect(within(dialog).getByLabelText(/name/i)).toHaveValue('');
  });

  it('sends the user to the login page when a write fails because the session ended', async () => {
    const user = userEvent.setup();
    const { router } = renderApp('/app/settings');
    await screen.findByRole('table', { name: 'API tokens' });
    mockBackend.state.sessionUserId = null;

    await user.click(screen.getByRole('button', { name: 'Create token' }));
    const dialog = await screen.findByRole('dialog', { name: 'Create an API token' });
    await user.type(within(dialog).getByLabelText(/name/i), 'Expired');
    await user.click(within(dialog).getByRole('button', { name: 'Create token' }));

    await waitFor(() => expect(router.state.location.pathname).toBe('/login'));
  });
});
