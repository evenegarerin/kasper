import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, beforeEach } from 'vitest';
import { renderApp } from '../../test/render';
import { resetMockBackend } from '../../test/server';

beforeEach(() => resetMockBackend({ loggedIn: true }));

async function branchSelect() {
  return screen.findByRole('combobox', { name: 'Branch' });
}

describe('repo detail', () => {
  it('selects the default branch by name when no branch is in the URL', async () => {
    renderApp('/app/repos/2');
    expect(await branchSelect()).toHaveTextContent('develop');
  });

  it('selects the default branch even when it is not the first branch', async () => {
    renderApp('/app/repos/1');
    expect(await branchSelect()).toHaveTextContent('main');
    expect(await screen.findByRole('table', { name: 'Technologies' })).toBeInTheDocument();
  });

  it('uses the branch from the URL and falls back for unknown ids', async () => {
    renderApp('/app/repos/1?branch=11');
    expect(await branchSelect()).toHaveTextContent('release/2.4');
  });

  it('falls back to the default branch for an unknown branch id', async () => {
    renderApp('/app/repos/1?branch=nope');
    expect(await branchSelect()).toHaveTextContent('main');
  });

  it('switches branches and updates the URL', async () => {
    const user = userEvent.setup();
    const { router } = renderApp('/app/repos/1');
    await user.click(await branchSelect());
    await user.click(within(screen.getByRole('listbox')).getByRole('option', { name: /release\/2\.4/ }));
    expect(router.state.location.search).toContain('branch=11');
    expect(await screen.findByRole('button', { name: 'org.apache.logging.log4j:log4j-core' })).toBeInTheDocument();
  });

  it('filters to technologies with findings and opens advisory details', async () => {
    const user = userEvent.setup();
    renderApp('/app/repos/1?branch=11');
    await screen.findByRole('table', { name: 'Technologies' });
    await user.click(screen.getByRole('switch', { name: 'Only with findings' }));
    expect(screen.queryByRole('button', { name: 'org.postgresql:postgresql' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'org.apache.logging.log4j:log4j-core' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('CVE-2021-44228')).toBeInTheDocument();
    expect(within(dialog).getByText('Critical')).toBeInTheDocument();
  });

  it('shows the file a component was found in', async () => {
    const user = userEvent.setup();
    renderApp('/app/repos/2');
    await screen.findByRole('table', { name: 'Technologies' });
    await user.click(screen.getByRole('button', { name: 'nodejs' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('Found in')).toBeInTheDocument();
    expect(within(dialog).getByText('.nvmrc')).toBeInTheDocument();
    expect(within(dialog).getAllByText('Runtime').length).toBeGreaterThan(0);
  });

  it('lists and searches components without a version', async () => {
    const user = userEvent.setup();
    renderApp('/app/repos/3');
    await screen.findByRole('table', { name: 'Technologies' });
    await user.type(screen.getByRole('searchbox', { name: 'Search' }), 'checkout');
    await user.click(screen.getByRole('button', { name: 'actions/checkout' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('Found in')).toBeInTheDocument();
    expect(within(dialog).getByText('.github/workflows/ci.yml')).toBeInTheDocument();
  });

  it('renders the dependency tree with a cycle marker', async () => {
    const user = userEvent.setup();
    renderApp('/app/repos/2?view=tree');
    const tree = await screen.findByRole('tree', { name: 'Dependency tree' });
    await user.click(screen.getByRole('button', { name: 'Expand all' }));
    expect(within(tree).getAllByText('circular dependency').length).toBeGreaterThan(0);
  });

  it('removes a branch after confirmation', async () => {
    const user = userEvent.setup();
    renderApp('/app/repos/1?branch=13');
    expect(await branchSelect()).toHaveTextContent('feature/payment-retry');
    await user.click(screen.getByRole('button', { name: 'Remove branch' }));
    const dialog = await screen.findByRole('dialog', { name: /remove branch feature\/payment-retry/i });
    await user.click(within(dialog).getByRole('button', { name: 'Remove branch' }));
    expect(await branchSelect()).toHaveTextContent('main');
  });
});
