import { useEffect } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import AdminApplications from '../../admin/applications';
import AdminRoles from '../../admin/roles';
import AdminUsers from '../../admin/users';
import AdminUserRoles from '../../admin/userRoles';
import APIKeys from '../APIKeys/APIKeys';
import SecuredObjects from './SecuredObjects';
import { useUserStore } from '../../../../store/userStore';
import { useConsoleStore } from '../../../../store/consoleStore';

type SecurityView =
  | 'secured-objects'
  | 'applications'
  | 'users'
  | 'user-roles'
  | 'roles'
  | 'api-keys';

const views: Record<SecurityView, React.ComponentType> = {
  'secured-objects': SecuredObjects,
  applications: AdminApplications,
  users: AdminUsers,
  'user-roles': AdminUserRoles,
  roles: AdminRoles,
  'api-keys': APIKeys,
};

const resolveView = (pathname: string): SecurityView => {
  const segment = pathname.split('/').filter(Boolean).slice(-1)[0];
  return segment && segment in views ? (segment as SecurityView) : 'users';
};

export default function SecurityWorkspace() {
  const location = useLocation();
  const navigate = useNavigate();
  const currentView = resolveView(location.pathname);
  const Component = views[currentView];
  const actor = useUserStore((state) => state.userInfo.principal_id);
  const consoleId = useConsoleStore((state) => state.consoleId);

  useEffect(() => {
    const pathParts = location.pathname.split('/').filter(Boolean);
    if (
      pathParts[0] !== 'platform' &&
      (pathParts[0] !== 'security' || pathParts.length === 1)
    ) {
      navigate(`/security/${currentView}${location.search}`, { replace: true });
    }
  }, [currentView, location.pathname, location.search, navigate]);

  // The Console shell renders the database-owned navigation and toolbar.
  return (
    <div className="h-full min-h-0 overflow-auto bg-slate-50">
      <p className="px-6 pt-4 text-sm text-slate-600">
        {currentView === 'users'
          ? 'Customer-visible identities. Project access comes from scoped role assignments, not separate users.'
          : currentView === 'roles'
            ? 'Role definitions retain their recorded platform, customer or console scope; the selected project does not change ownership.'
            : currentView === 'user-roles'
              ? 'Assignments show their recorded scope. The effective-grant inspector below selects its own query context.'
              : currentView === 'applications'
                ? 'Shared console navigation configuration.'
                : 'The scope selected within this view determines its query context.'}
      </p>
      <Component key={`${currentView}:${actor}:${consoleId}`} />
    </div>
  );
}
