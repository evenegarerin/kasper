import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { delay, http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';
import type { NotificationSettings } from '../../api/types';
import { renderApp } from '../../test/render';
import { mockBackend, resetMockBackend, server } from '../../test/server';

beforeEach(() => resetMockBackend({ loggedIn: true }));

const PATH = '/app/settings?section=notifications';

const findDefaultSwitch = () => screen.findByRole('switch', { name: /Daily warning emails/ });

function holdPuts(respond: (body: NotificationSettings, index: number) => Response = (body) => HttpResponse.json(body)) {
  const bodies: NotificationSettings[] = [];
  const releases: Array<() => void> = [];
  let inFlight = 0;
  let maxInFlight = 0;
  server.use(
    http.put('/api/notification-settings', async ({ request }) => {
      inFlight += 1;
      maxInFlight = Math.max(maxInFlight, inFlight);
      const body = (await request.json()) as NotificationSettings;
      const index = bodies.push(body) - 1;
      await new Promise<void>((resolve) => releases.push(resolve));
      inFlight -= 1;
      const response = respond(body, index);
      if (response.ok) mockBackend.state.notificationSettings = body;
      return response;
    }),
  );
  return { bodies, releases, maxInFlight: () => maxInFlight };
}

async function chooseOverride(user: ReturnType<typeof userEvent.setup>, option: string) {
  await user.click(await screen.findByRole('combobox', { name: 'Daily warning emails for acme/checkout-service' }));
  await user.click(within(await screen.findByRole('listbox')).getByRole('option', { name: option }));
}

describe('notification settings autosave', () => {
  it('saves the default switch immediately without a save button', async () => {
    const user = userEvent.setup();
    renderApp(PATH);
    const toggle = await findDefaultSwitch();
    expect(toggle).toBeChecked();
    expect(screen.queryByRole('button', { name: /save/i })).not.toBeInTheDocument();

    await user.click(toggle);

    expect(toggle).not.toBeChecked();
    await waitFor(() => expect(mockBackend.state.notificationSettings.defaultMode).toBe('OFF'));
    expect(await screen.findByText('Changes are saved automatically.')).toBeInTheDocument();
  });

  it('saves a per-repository override immediately', async () => {
    const user = userEvent.setup();
    renderApp(PATH);
    await user.click(await screen.findByRole('combobox', { name: 'Daily warning emails for acme/checkout-service' }));
    await user.click(within(await screen.findByRole('listbox')).getByRole('option', { name: 'Off' }));

    await waitFor(() =>
      expect(mockBackend.state.notificationSettings.repos).toContainEqual({ repositoryId: 1, mode: 'OFF' }),
    );
  });

  it('sends quick changes one after another and ends with the last state', async () => {
    const bodies: NotificationSettings[] = [];
    let inFlight = 0;
    let maxInFlight = 0;
    server.use(
      http.put('/api/notification-settings', async ({ request }) => {
        inFlight += 1;
        maxInFlight = Math.max(maxInFlight, inFlight);
        const body = (await request.json()) as NotificationSettings;
        bodies.push(body);
        await delay(60);
        mockBackend.state.notificationSettings = body;
        inFlight -= 1;
        return HttpResponse.json(body);
      }),
    );
    const user = userEvent.setup();
    renderApp(PATH);
    const toggle = await findDefaultSwitch();

    await user.click(toggle);
    await user.click(toggle);
    await user.click(toggle);

    expect(toggle).not.toBeChecked();
    expect(await screen.findByText('Changes are saved automatically.')).toBeInTheDocument();
    expect(maxInFlight).toBe(1);
    expect(bodies.at(-1)?.defaultMode).toBe('OFF');
    expect(mockBackend.state.notificationSettings.defaultMode).toBe('OFF');
    expect(toggle).not.toBeChecked();
  });

  it('reverts the change and shows an error when saving fails', async () => {
    server.use(
      http.put('/api/notification-settings', () => HttpResponse.json({ error: 'conflict', message: 'Nope.' }, { status: 409 })),
    );
    const user = userEvent.setup();
    renderApp(PATH);
    const toggle = await findDefaultSwitch();

    await user.click(toggle);

    expect(await screen.findByText('Could not save the settings.')).toBeInTheDocument();
    await waitFor(() => expect(toggle).toBeChecked());
    expect(mockBackend.state.notificationSettings.defaultMode).toBe('ON');
  });

  it('keeps a pending change across section switches and sends it with the next change', async () => {
    const puts = holdPuts();
    const user = userEvent.setup();
    renderApp(PATH);

    await user.click(await findDefaultSwitch());
    await waitFor(() => expect(puts.bodies).toHaveLength(1));

    const tabs = screen.getByRole('tablist', { name: 'Settings sections' });
    await user.click(within(tabs).getByRole('tab', { name: 'API tokens' }));
    expect(await screen.findByRole('heading', { level: 2, name: 'API tokens' })).toBeInTheDocument();
    await user.click(within(tabs).getByRole('tab', { name: 'Notifications' }));

    expect(await findDefaultSwitch()).not.toBeChecked();
    expect(screen.getByText('Saving…')).toBeInTheDocument();

    await chooseOverride(user, 'Off');
    expect(puts.bodies).toHaveLength(1);

    puts.releases[0]!();
    await waitFor(() => expect(puts.bodies).toHaveLength(2));
    expect(puts.bodies[1]).toMatchObject({ defaultMode: 'OFF', repos: expect.arrayContaining([{ repositoryId: 1, mode: 'OFF' }]) });
    puts.releases[1]!();

    expect(await screen.findByText('Changes are saved automatically.')).toBeInTheDocument();
    expect(puts.maxInFlight()).toBe(1);
    expect(await findDefaultSwitch()).not.toBeChecked();
    expect(mockBackend.state.notificationSettings.defaultMode).toBe('OFF');
  });

  it('drops only the failed change when a later change is queued', async () => {
    const puts = holdPuts((body, index) =>
      index === 0 ? HttpResponse.json({ error: 'conflict', message: 'Nope.' }, { status: 409 }) : HttpResponse.json(body),
    );
    const user = userEvent.setup();
    renderApp(PATH);
    const toggle = await findDefaultSwitch();

    await user.click(toggle);
    await waitFor(() => expect(puts.bodies).toHaveLength(1));
    await chooseOverride(user, 'Off');
    expect(toggle).not.toBeChecked();

    puts.releases[0]!();
    expect(await screen.findByText('Could not save the settings.')).toBeInTheDocument();
    await waitFor(() => expect(puts.bodies).toHaveLength(2));
    expect(toggle).toBeChecked();
    expect(puts.bodies[1]).toMatchObject({ defaultMode: 'ON', repos: expect.arrayContaining([{ repositoryId: 1, mode: 'OFF' }]) });

    puts.releases[1]!();
    expect(await screen.findByText('Changes are saved automatically.')).toBeInTheDocument();
    expect(toggle).toBeChecked();
    expect(screen.getByRole('combobox', { name: 'Daily warning emails for acme/checkout-service' })).toHaveTextContent('Off');
    expect(mockBackend.state.notificationSettings).toMatchObject({ defaultMode: 'ON', repos: expect.arrayContaining([{ repositoryId: 1, mode: 'OFF' }]) });
  });

  it('groups the per-repository overrides under their own heading', async () => {
    renderApp(PATH);
    const group = await screen.findByRole('region', { name: 'Per-repository overrides' });
    expect(within(group).getByRole('list', { name: 'Notification overrides per repository' })).toBeInTheDocument();
    expect(screen.getByRole('region', { name: 'Notifications' })).toContainElement(group);
  });
});
