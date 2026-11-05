import { screen, waitForElementToBeRemoved, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it } from 'vitest';
import { renderApp } from '../../test/render';
import { mockBackend, resetMockBackend } from '../../test/server';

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
    await waitForElementToBeRemoved(() => screen.queryByRole('dialog'));
    expect(within(table).getByText('Old desktop')).toBeInTheDocument();

    await user.click(within(table).getByRole('button', { name: 'Delete token Old desktop' }));
    await user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Delete token' }));
    await waitForElementToBeRemoved(() => within(table).queryByText('Old desktop'));
  });
});
