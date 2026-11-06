import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { delay, http, HttpResponse } from 'msw';
import { describe, expect, it, vi } from 'vitest';
import { hookSnippet } from '../../config';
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

    const link = await within(section).findByRole('link', { name: 'here (the hook script, opens in a new tab)' });
    expect(link).toHaveAttribute('href', MOCK_HOOK_INFO.url);
    expect(link).toHaveAttribute('target', '_blank');
    expect(link).toHaveAttribute('rel', 'noopener noreferrer');
    expect(link).toHaveTextContent('here');
    expect(within(section).getByText(/Pinned against a hash, so nobody can change what runs on your computer\./)).toBeInTheDocument();
  });

  it('marks the url and expected_hash lines with footnotes that link to the matching notes', async () => {
    renderApp('/');
    const section = await setupSection();
    const code = await within(section).findByLabelText('Code: .git/hooks/pre-push');

    const lines = code.textContent.split('\n');
    for (const [n, prefix] of [
      [1, 'url='],
      [2, 'expected_hash='],
    ] as const) {
      const marker = within(code).getByRole('link', { name: `Footnote ${n}` });
      expect(marker).toHaveAttribute('href', `#fn-hook-${n}`);
      expect(marker).toHaveAttribute('data-marker', String(n));
      expect(marker).toHaveTextContent(/^$/);
      // The marker sits at the end of its line.
      expect(marker.previousSibling?.textContent).toBe(lines.find((l) => l.trimStart().startsWith(prefix)));

      const note = section.querySelector(`#fn-hook-${n}`);
      expect(note).not.toBeNull();
      expect(note?.querySelector('sup')).toHaveTextContent(String(n));
    }
    expect(section.querySelector('#fn-hook-1')).toHaveTextContent(/Check out exactly what the script does here/);
    expect(section.querySelector('#fn-hook-2')).toHaveTextContent(/Pinned against a hash/);
  });

  it('highlights the snippet as bash', async () => {
    renderApp('/');
    const section = await setupSection();
    const code = await within(section).findByLabelText('Code: .git/hooks/pre-push');

    const tokens = (cls: string) => Array.from(code.querySelectorAll(`.token.${cls}`)).map((el) => el.textContent);
    expect(tokens('keyword')).toEqual(expect.arrayContaining(['if', 'then', 'fi']));
    expect(tokens('comment')).toEqual(['# 1. Load the script', '# 2. Verify the hash', '# 3. Run the script']);
    expect(tokens('builtin')).toEqual(expect.arrayContaining(['printf', 'echo', 'exit']));
    expect(tokens('function')).toEqual(expect.arrayContaining(['curl', 'sha256sum', 'cut', 'bash']));
    expect(tokens('string')).toContain(`"${MOCK_HOOK_INFO.url}"`);
    expect(tokens('variable')).toEqual(expect.arrayContaining(['$url', '$@']));
    expect(code.querySelector('[style]')).toBeNull();
  });

  it('copies the plain snippet, without footnote markers', async () => {
    const user = userEvent.setup();
    const writeText = vi.spyOn(navigator.clipboard, 'writeText');
    renderApp('/');
    const section = await setupSection();
    const code = await within(section).findByLabelText('Code: .git/hooks/pre-push');

    const snippet = hookSnippet(MOCK_HOOK_INFO.url, MOCK_HOOK_INFO.sha256);
    // What a manual selection of the block yields: markers carry no text content.
    expect(code.textContent).toBe(snippet);

    await user.click(within(section).getByRole('button', { name: 'Copy hook snippet' }));
    expect(writeText).toHaveBeenCalledWith(snippet);
    await expect(navigator.clipboard.readText()).resolves.toBe(snippet);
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
