import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { DEMO_EMAIL } from '../../mocks/seed';
import { renderApp } from '../../test/render';
import { resetMockBackend } from '../../test/server';

const header = () => screen.getByRole('banner');

describe('landing header session actions', () => {
  it('offers log in and create account when /api/me answers 401', async () => {
    renderApp('/');

    const register = await within(header()).findByRole('link', { name: 'Create account' });
    expect(register).toHaveAttribute('href', '/register');
    expect(within(header()).getByRole('link', { name: 'Log in', hidden: true })).toHaveAttribute('href', '/login');
    expect(within(header()).queryByRole('link', { name: 'Open app', hidden: true })).not.toBeInTheDocument();
    expect(within(header()).queryByText(`Signed in as ${DEMO_EMAIL}`)).not.toBeInTheDocument();
  });

  it('shows the account menu instead of Open app when signed in', async () => {
    resetMockBackend({ loggedIn: true });
    const user = userEvent.setup();
    renderApp('/');

    const menuButton = await within(header()).findByRole('button', { name: 'Account menu' });
    expect(within(header()).getByText(DEMO_EMAIL)).toBeInTheDocument();
    expect(within(header()).queryByRole('link', { name: 'Open app', hidden: true })).not.toBeInTheDocument();
    expect(within(header()).queryByRole('link', { name: 'Log in', hidden: true })).not.toBeInTheDocument();
    expect(within(header()).queryByRole('link', { name: 'Create account', hidden: true })).not.toBeInTheDocument();

    await user.click(menuButton);

    const menu = await screen.findByRole('menu');
    expect(within(menu).getByText('Signed in as')).toBeInTheDocument();
    expect(within(menu).getByRole('menuitem', { name: 'Repositories' })).toHaveAttribute('href', '/app');
    expect(within(menu).getByRole('menuitem', { name: 'Settings' })).toHaveAttribute('href', '/app/settings');
    expect(within(menu).getByRole('menuitem', { name: 'Log out' })).toBeInTheDocument();
  });

  it('returns the header to Log in after logging out on the landing page', async () => {
    resetMockBackend({ loggedIn: true });
    const user = userEvent.setup();
    const { router } = renderApp('/');

    await user.click(await within(header()).findByRole('button', { name: 'Account menu' }));
    await user.click(await screen.findByRole('menuitem', { name: 'Log out' }));
    await waitFor(() => expect(screen.queryByRole('menu')).not.toBeInTheDocument());

    expect(await within(header()).findByRole('link', { name: 'Create account' })).toHaveAttribute('href', '/register');
    expect(within(header()).getByRole('link', { name: 'Log in', hidden: true })).toHaveAttribute('href', '/login');
    expect(within(header()).queryByRole('button', { name: 'Account menu' })).not.toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/');
  });

  it('opens the account menu from the hero Open app button', async () => {
    resetMockBackend({ loggedIn: true });
    const user = userEvent.setup();
    renderApp('/');

    const [heroOpenApp] = await screen.findAllByRole('button', { name: 'Open app' });
    expect(heroOpenApp).toHaveAttribute('aria-haspopup', 'true');
    expect(heroOpenApp).not.toHaveAttribute('aria-expanded');

    await user.click(heroOpenApp);

    const menu = await screen.findByRole('menu');
    expect(heroOpenApp).toHaveAttribute('aria-expanded', 'true');
    expect(document.getElementById(heroOpenApp.getAttribute('aria-controls') ?? '')).toContainElement(menu);
    expect(within(menu).getByRole('menuitem', { name: 'Repositories' })).toHaveAttribute('href', '/app');
    expect(within(menu).getByRole('menuitem', { name: 'Settings' })).toHaveAttribute('href', '/app/settings');
    expect(within(menu).getByRole('menuitem', { name: 'Log out' })).toBeInTheDocument();
  });
});
