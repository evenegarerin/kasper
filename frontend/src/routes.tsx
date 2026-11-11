import { lazy } from 'react';
import type { RouteObject } from 'react-router';
import { LandingPage } from './features/landing/LandingPage';
import { LoginPage } from './features/auth/LoginPage';
import { RegisterPage } from './features/auth/RegisterPage';
import { VerifyPage } from './features/auth/VerifyPage';
import { ResetRequestPage } from './features/auth/ResetRequestPage';
import { ResetConfirmPage } from './features/auth/ResetConfirmPage';
import { UnsubscribePage } from './features/auth/UnsubscribePage';
import { AppLayout } from './features/app/AppLayout';
import { NotFoundPage } from './features/app/NotFoundPage';
import { RouteError } from './features/app/RouteError';

const DashboardPage = lazy(() => import('./features/repos/DashboardPage'));
const RepoDetailPage = lazy(() => import('./features/repos/RepoDetailPage'));
const SettingsPage = lazy(() => import('./features/settings/SettingsPage'));

export const routes: RouteObject[] = [
  {
    errorElement: <RouteError />,
    children: [
      { path: '/', element: <LandingPage /> },
      { path: '/login', element: <LoginPage /> },
      { path: '/register', element: <RegisterPage /> },
      { path: '/verify', element: <VerifyPage /> },
      { path: '/reset-password', element: <ResetRequestPage /> },
      { path: '/reset-password/confirm', element: <ResetConfirmPage /> },
      { path: '/unsubscribe', element: <UnsubscribePage /> },
      {
        path: '/app',
        element: <AppLayout />,
        children: [
          { index: true, element: <DashboardPage /> },
          { path: 'repos/:repoId', element: <RepoDetailPage /> },
          { path: 'settings', element: <SettingsPage /> },
        ],
      },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];
