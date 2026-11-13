import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it } from 'vitest';
import { renderApp } from '../../test/render';
import { resetMockBackend } from '../../test/server';

beforeEach(() => resetMockBackend({ loggedIn: true }));

describe('app account menu', () => {
  it('has a Repositories entry that links to /app', async () => {
    const user = userEvent.setup();
    renderApp('/app/settings');

    await user.click(await screen.findByRole('button', { name: 'Account menu' }));

    const menu = await screen.findByRole('menu');
    const repositories = await screen.findByRole('menuitem', { name: 'Repositories' });
    expect(menu).toContainElement(repositories);
    expect(repositories).toHaveAttribute('href', '/app');
  });

  it('closes the menu and navigates to /app when Repositories is chosen', async () => {
    const user = userEvent.setup();
    const { router } = renderApp('/app/settings');

    await user.click(await screen.findByRole('button', { name: 'Account menu' }));
    await user.click(await screen.findByRole('menuitem', { name: 'Repositories' }));

    expect(router.state.location.pathname).toBe('/app');
    await waitFor(() => expect(screen.queryByRole('menu')).not.toBeInTheDocument());
  });

  it('links the wordmark to the landing page', async () => {
    renderApp('/app/settings');

    expect(await screen.findByRole('link', { name: 'Kasper home' })).toHaveAttribute('href', '/');
  });
});
