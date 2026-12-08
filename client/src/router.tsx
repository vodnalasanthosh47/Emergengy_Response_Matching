import { createBrowserRouter } from 'react-router';
import { ChooseRolePage } from './pages/auth/ChooseRolePage';
import { ForgotPasswordPage } from './pages/auth/ForgotPasswordPage';
import { LoginPage } from './pages/auth/LoginPage';
import { RegisterPage } from './pages/auth/RegisterPage';
import { NotFoundPage } from './pages/shared/NotFoundPage';
import { GuestOnly, RoleLayout } from './presentation/RoleLayout';

/**
 * Every screen, and who may see it. Sign-in screens load at once; the rest load on first visit,
 * so a phone on a slow network starts fast.
 *
 * No screen path may start with an API prefix (/auth/, /me, /resources, /requests, /tasks,
 * /handovers, /events, /tracking): the ingress sends those to the services, so reloading such a
 * page would return JSON instead of the app.
 */
export const routes = [
  {
    element: <GuestOnly />,
    children: [
      { path: '/', element: <ChooseRolePage /> },
      { path: '/login/:role', element: <LoginPage /> },
      { path: '/register/:role', element: <RegisterPage /> },
      { path: '/forgot-password', element: <ForgotPasswordPage /> },
    ],
  },
  {
    element: <RoleLayout roles={['user']} />,
    children: [
      { path: '/help', lazy: async () => ({ Component: (await import('./pages/user/RequestHelpPage')).RequestHelpPage }) },
      { path: '/my-requests', lazy: async () => ({ Component: (await import('./pages/user/MyRequestsPage')).MyRequestsPage }) },
      { path: '/my-requests/:id', lazy: async () => ({ Component: (await import('./pages/user/RequestDetailPage')).RequestDetailPage }) },
    ],
  },
  {
    element: <RoleLayout roles={['volunteer']} />,
    children: [
      { path: '/volunteer', lazy: async () => ({ Component: (await import('./pages/volunteer/VolunteerHomePage')).VolunteerHomePage }) },
      { path: '/history', lazy: async () => ({ Component: (await import('./pages/volunteer/PastTasksPage')).PastTasksPage }) },
      { path: '/volunteer/tasks/:id', lazy: async () => ({ Component: (await import('./pages/volunteer/TaskDetailPage')).TaskDetailPage }) },
    ],
  },
  {
    element: <RoleLayout roles={['organisation']} />,
    children: [
      { path: '/org/inventory', lazy: async () => ({ Component: (await import('./pages/organisation/InventoryPage')).InventoryPage }) },
      { path: '/org/handovers', lazy: async () => ({ Component: (await import('./pages/organisation/HandoversPage')).HandoversPage }) },
    ],
  },
  {
    element: <RoleLayout roles={['user', 'volunteer', 'organisation']} />,
    children: [{ path: '/profile', lazy: async () => ({ Component: (await import('./pages/shared/ProfilePage')).ProfilePage }) }],
  },
  { path: '*', element: <NotFoundPage /> },
];

export const router = createBrowserRouter(routes);
