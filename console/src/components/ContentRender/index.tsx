import { useCurrentPath } from '../../hooks/useCurrentPath';
import { useCurrentConsoleZoneObjectByPath } from '../../hooks/useCurrentConsoleZoneObjectByPath';
import AuthProtected from '../AuthProtected';
import Connections from '../TemplatePages/everyarrow/Connections/Connections';
import Analyze from '../TemplatePages/everyarrow/Analyze';
import BillingHistory from '../TemplatePages/everyarrow/Billing/BillingHistory';
import DefaultPage from '../DefaultPage';
import PipelinesWorkspace from '../TemplatePages/everyarrow/PipelinesWorkspace';
import SecurityWorkspace from '../TemplatePages/everyarrow/SecurityWorkspace';
import Foundry from '../TemplatePages/everyarrow/Foundry';
import Operations from '../TemplatePages/everyarrow/Operations';
import OperationsHome from '../TemplatePages/everyarrow/Operations/OperationsHome';
import NavigationLanding from '../NavigationLanding';
import ComingSoon from '../ComingSoon';
import AdminConfiguration from '../TemplatePages/admin/configuration';
import Builder from '../TemplatePages/everyarrow/Operations/Builder';
import Projects from '../TemplatePages/everyarrow/Projects';
import Error404Page from '../Error404Page';
import Error403Page from '../Error403Page';
import ConsoleConfigurationErrorPage from '../ConsoleConfigurationErrorPage';
import {
  findConsoleFeatureByPath,
  isProjectScopedConsolePath,
  normalizeConsoleFeaturePath,
} from '../../modules/consoleModules';
import { Navigate } from 'react-router-dom';
import { activeProjectId } from '../../projects/activeProject';
import { resolveConsoleRouteAccess } from '../../services/consoleRouteAuthorization';

interface componentProps {
  text?: string;
  path?: string;
}

interface RoutesProps {
  [key: string]: {
    component: React.ComponentType<componentProps>;
    props?: componentProps;
  };
}

// routes opening marker | do not remove this comment
const routes: RoutesProps = {
  'navigation-container': { component: NavigationLanding },
  'coming-soon': { component: ComingSoon },
  'admin-configuration': { component: AdminConfiguration },
  '/': { component: DefaultPage },
  projects: { component: Projects },
  applications: { component: SecurityWorkspace },
  roles: { component: SecurityWorkspace },
  users: { component: SecurityWorkspace },
  'user-roles': { component: SecurityWorkspace },
  security: { component: SecurityWorkspace },
  'secured-objects': { component: SecurityWorkspace },
  connections: { component: Connections },
  connection: { component: Connections },
  'event-manager': { component: Connections },
  pipelines: { component: PipelinesWorkspace },
  dittoe: { component: PipelinesWorkspace },
  analyze: { component: Analyze },
  perch: { component: Analyze },
  billing: { component: BillingHistory },
  orchestrations: { component: PipelinesWorkspace },
  'api-keys': { component: SecurityWorkspace },
  foundry: { component: Foundry },
  'api-builder': { component: Foundry },
  operations: { component: OperationsHome },
  builder: { component: Builder },
  bugstomper: { component: Operations },
  'surface-checks': { component: Operations },
  'registry-checks': { component: Operations },
  'architecture-checks': { component: Operations },
  // 'pipeline-viewer': { component: PipelineViewer },
};
// routes closing marker | do not remove this comment

const useRenderContent = (
  routes: RoutesProps
): {
  route: {
    component: React.ComponentType<componentProps>;
    props?: componentProps;
  };
  isAuthProtected: boolean;
  normalizedPath: string;
} => {
  const requestedPath = useCurrentPath();
  const zoneObject = useCurrentConsoleZoneObjectByPath();
  const currentPath = normalizeConsoleFeaturePath(
    zoneObject?.embedded_path || requestedPath
  );
  const feature = findConsoleFeatureByPath(currentPath);
  const handlerKey = normalizeConsoleFeaturePath(
    zoneObject?.component_key_name || currentPath
  );
  const isAuthProtected = Boolean(
    zoneObject?.is_auth_protected ?? feature?.isAuthProtected
  );
  const routeAccess = resolveConsoleRouteAccess({
    isRoot: currentPath === '/',
    isRegisteredRoute: Boolean(routes[handlerKey]),
    zoneObject,
  });

  if (routeAccess === 'forbidden') {
    return {
      route: { component: Error403Page },
      isAuthProtected: false,
      normalizedPath: currentPath,
    };
  }

  if (zoneObject && !routes[handlerKey]) {
    return {
      route: {
        component: ConsoleConfigurationErrorPage,
        props: {
          text: `The database item "${zoneObject.name || currentPath}" references an unregistered UI handler.`,
          path: handlerKey,
        },
      },
      isAuthProtected,
      normalizedPath: currentPath,
    };
  }

  if (!routes[handlerKey]) {
    return {
      route: { component: Error404Page },
      isAuthProtected: false,
      normalizedPath: currentPath,
    };
  }

  return {
    route: routes[handlerKey],
    isAuthProtected,
    normalizedPath: currentPath,
  };
};

const ContentRender = () => {
  const {
    route: { component: Component, props },
    isAuthProtected,
    normalizedPath,
  } = useRenderContent(routes);

  if (isProjectScopedConsolePath(normalizedPath) && !activeProjectId()) {
    return <Navigate to="/projects" replace />;
  }

  return isAuthProtected ? (
    <AuthProtected>
      <Component {...(props || {})} />
    </AuthProtected>
  ) : (
    <Component {...(props || {})} />
  );
};

export default ContentRender;
