import { screen, within } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { MOCK_HOOK_INFO } from '../../mocks/handlers';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

async function setupSection() {
  return screen.findByRole('region', { name: 'Five minutes, once per repository' });
}

describe('landing setup snippet', () => {
  it('shows the snippet with the URL and hash from GET /api/hook', async () => {
    renderApp('/');
    const section = await setupSection();

    const code = await within(section).findByLabelText('Code: .git/hooks/pre-push');
    expect(code).toHaveTextContent(`url="${MOCK_HOOK_INFO.url}"`);
    expect(code).toHaveTextContent(`expected_hash="${MOCK_HOOK_INFO.sha256}"`);
    expect(within(section).getAllByText(MOCK_HOOK_INFO.sha256, { exact: false })).not.toHaveLength(0);
    expect(within(section).getByRole('button', { name: 'Copy hook snippet' })).toBeEnabled();
    expect(within(section).queryByRole('alert')).not.toBeInTheDocument();
  });

  it('links to the hook script the snippet downloads, in a new tab', async () => {
    renderApp('/');
    const section = await setupSection();

    const link = await within(section).findByRole('link', { name: 'View the hook script (opens in a new tab)' });
    expect(link).toHaveAttribute('href', MOCK_HOOK_INFO.url);
    expect(link).toHaveAttribute('target', '_blank');
    expect(link).toHaveAttribute('rel', 'noopener noreferrer');
    expect(link).toHaveTextContent('here');
    expect(within(section).getByText(/Pinned against a hash, so nobody can change what runs on your computer\./)).toBeInTheDocument();
  });

  it('shows placeholders and a disabled copy button while loading', async () => {
    server.use(
      http.get('/api/hook', async () => {
        await delay('infinite');
        return HttpResponse.json(MOCK_HOOK_INFO);
      }),
    );
    renderApp('/');
    const section = await setupSection();

    expect(within(section).getByRole('status', { name: 'Loading .git/hooks/pre-push' })).toBeInTheDocument();
    expect(within(section).getByText('Loading…')).toBeInTheDocument();
    expect(within(section).getByRole('button', { name: 'Copy hook snippet' })).toBeDisabled();
    expect(within(section).queryByLabelText('Code: .git/hooks/pre-push')).not.toBeInTheDocument();
  });

  it('replaces the snippet with a release hint on 503 hook_unavailable', async () => {
    server.use(
      http.get('/api/hook', () =>
        HttpResponse.json({ error: 'hook_unavailable', message: 'Hook not released' }, { status: 503 }),
      ),
    );
    renderApp('/');
    const section = await setupSection();

    const alert = await within(section).findByRole('alert');
    expect(alert).toHaveTextContent('The hook snippet isn’t available right now');
    // Vitest runs in dev mode, so the hint for developers is shown.
    expect(alert).toHaveTextContent('just hook-release');
    expect(within(section).queryByRole('button', { name: 'Copy hook snippet' })).not.toBeInTheDocument();
    expect(within(section).queryByText('Pinned SHA-256')).not.toBeInTheDocument();
  });

  it('rejects a malformed hash instead of showing a snippet that blocks every push', async () => {
    server.use(http.get('/api/hook', () => HttpResponse.json({ ...MOCK_HOOK_INFO, sha256: 'REPLACE_WITH_RELEASE_HASH' })));
    renderApp('/');
    const section = await setupSection();

    const alert = await within(section).findByRole('alert');
    expect(alert).toHaveTextContent('Couldn’t load the hook snippet');
    expect(within(alert).getByRole('button', { name: 'Try again' })).toBeInTheDocument();
    expect(within(section).queryByText('REPLACE_WITH_RELEASE_HASH', { exact: false })).not.toBeInTheDocument();
    expect(within(section).queryByRole('button', { name: 'Copy hook snippet' })).not.toBeInTheDocument();
  });
});
