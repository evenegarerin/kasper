import { render, screen } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { describe, expect, it } from 'vitest';
import { ApiError } from '../../api/client';
import { changeLanguage } from '../../i18n';
import { RouteError } from './RouteError';

function renderFailingRoute(error: unknown) {
  const router = createMemoryRouter(
    [
      {
        path: '/',
        loader: () => {
          throw error;
        },
        element: null,
        errorElement: <RouteError />,
      },
    ],
    { initialEntries: ['/'] },
  );
  render(<RouterProvider router={router} />);
}

describe('RouteError', () => {
  it('shows a translated message instead of the backend text', async () => {
    await changeLanguage('de');
    renderFailingRoute(new ApiError(429, 'rate_limited', 'Too many requests, try again later'));
    expect(await screen.findByRole('alert')).toHaveTextContent('Zu viele Versuche');
    expect(screen.queryByText(/Too many requests/)).not.toBeInTheDocument();
  });

  it('does not show raw messages of other errors', async () => {
    renderFailingRoute(new Error('Cannot read properties of undefined'));
    await screen.findByRole('heading', { level: 1 });
    expect(screen.queryByText(/Cannot read properties/)).not.toBeInTheDocument();
  });
});
