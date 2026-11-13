import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, describe, expect, it } from 'vitest';
import { changeLanguage } from '../../i18n';
import { DEMO_UNSUBSCRIBE_TOKEN } from '../../mocks/seed';
import { renderApp } from '../../test/render';
import { mockBackend, server } from '../../test/server';

afterEach(() => server.events.removeAllListeners());

const countUnsubscribeRequests = () => {
  const seen = { count: 0 };
  server.events.on('request:start', ({ request }) => {
    if (new URL(request.url).pathname === '/api/unsubscribe') seen.count++;
  });
  return seen;
};

describe('unsubscribe page', () => {
  it('waits for the click, then turns off all notification emails', async () => {
    const user = userEvent.setup();
    const requests = countUnsubscribeRequests();
    renderApp(`/unsubscribe?token=${DEMO_UNSUBSCRIBE_TOKEN}`);

    const button = await screen.findByRole('button', { name: 'Turn off Kasper emails' });
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(requests.count).toBe(0);
    expect(mockBackend.state.notificationSettings.defaultMode).toBe('ON');

    await user.click(button);

    expect(await screen.findByText('You won’t get warning emails anymore.')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'your settings' })).toHaveAttribute('href', '/app/settings?section=notifications');
    expect(requests.count).toBe(1);
    expect(mockBackend.state.notificationSettings.defaultMode).toBe('OFF');
    expect(mockBackend.state.notificationSettings.repos.some((r) => r.mode === 'ON')).toBe(false);
  });

  it('shows a friendly error for an invalid token', async () => {
    const user = userEvent.setup();
    renderApp('/unsubscribe?token=not-a-real-token');
    await user.click(await screen.findByRole('button', { name: 'Turn off Kasper emails' }));

    expect(await screen.findByRole('heading', { name: 'This unsubscribe link doesn’t work' })).toBeInTheDocument();
    expect(screen.getByText('The link is invalid or has expired.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Turn off Kasper emails' })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Open notification settings' })).toHaveAttribute('href', '/app/settings?section=notifications');
    expect(mockBackend.state.notificationSettings.defaultMode).toBe('ON');
  });

  it('explains a link without a token without calling the server', async () => {
    const requests = countUnsubscribeRequests();
    renderApp('/unsubscribe');
    expect(await screen.findByText(/This link has no token/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Turn off Kasper emails' })).not.toBeInTheDocument();
    expect(requests.count).toBe(0);
  });

  it('offers a retry after a network error', async () => {
    const user = userEvent.setup();
    server.use(http.post('/api/unsubscribe', () => HttpResponse.error(), { once: true }));
    renderApp(`/unsubscribe?token=${DEMO_UNSUBSCRIBE_TOKEN}`);
    await user.click(await screen.findByRole('button', { name: 'Turn off Kasper emails' }));

    expect(await screen.findByRole('alert')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByText('You won’t get warning emails anymore.')).toBeInTheDocument();
  });

  it('speaks German', async () => {
    await changeLanguage('de');
    renderApp(`/unsubscribe?token=${DEMO_UNSUBSCRIBE_TOKEN}`);
    expect(await screen.findByRole('button', { name: 'Kasper-Mails abbestellen' })).toBeInTheDocument();
  });
});
