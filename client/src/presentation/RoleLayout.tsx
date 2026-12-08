import { useState } from 'react';
import { Navigate, Outlet, useLocation } from 'react-router';
import { ArrowLeftRight, History, House, LifeBuoy, List, Package, User } from 'lucide-react';
import { Alert } from '../components/Alert';
import { AppShell, type NavItem } from '../components/AppShell';
import { ROLE_INFO, type Role } from '../models/role';
import { takeFlashNotice } from './flashNotice';
import { LiveUpdatesProvider } from './LiveUpdates';
import { VolunteerGps } from './volunteer/VolunteerGps';
import { useSession } from './SessionContext';

const ICON = 'size-5';

const NAV: Record<Role, NavItem[]> = {
  user: [
    { to: '/help', label: 'Get help', icon: <LifeBuoy className={ICON} /> },
    { to: '/my-requests', label: 'Requests', icon: <List className={ICON} /> },
    { to: '/profile', label: 'Profile', icon: <User className={ICON} /> },
  ],
  volunteer: [
    { to: '/volunteer', label: 'Home', icon: <House className={ICON} /> },
    { to: '/history', label: 'History', icon: <History className={ICON} /> },
    { to: '/profile', label: 'Profile', icon: <User className={ICON} /> },
  ],
  organisation: [
    { to: '/org/inventory', label: 'Inventory', icon: <Package className={ICON} /> },
    { to: '/org/handovers', label: 'Handovers', icon: <ArrowLeftRight className={ICON} /> },
    { to: '/profile', label: 'Profile', icon: <User className={ICON} /> },
  ],
};

/**
 * The frame for signed-in pages. Signed-out visitors go to the start; a signed-in person on
 * another role's page goes to their own home.
 */
export function RoleLayout({ roles }: { roles: Role[] }) {
  const { session, signOut } = useSession();
  const location = useLocation();
  if (!session) return <Navigate to="/" replace state={{ from: location.pathname }} />;
  if (!roles.includes(session.role)) return <Navigate to={ROLE_INFO[session.role].home} replace />;
  return (
    <LiveUpdatesProvider>
      {session.role === 'volunteer' && <VolunteerGps />}
      <AppShell nav={NAV[session.role]} accountLabel={ROLE_INFO[session.role].label} onSignOut={signOut} wide={session.role === 'organisation'}>
        <Notice key={location.pathname} />
        <Outlet />
      </AppShell>
    </LiveUpdatesProvider>
  );
}

/** A one-off message handed over by the previous screen (setFlashNotice), shown until the next page. */
function Notice() {
  const [notice] = useState(takeFlashNotice);
  return notice ? <div className="mb-4"><Alert tone="info">{notice}</Alert></div> : null;
}

/** Signed-in people skip the sign-in screens. */
export function GuestOnly() {
  const { session } = useSession();
  return session ? <Navigate to={ROLE_INFO[session.role].home} replace /> : <Outlet />;
}
