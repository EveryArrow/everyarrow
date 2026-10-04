import { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';
import { TEMPLATE_TYPES } from '../../enums/TemplateTypes';
import Switch from './Switch';
import GridButton from './GridButton';
import NotificationDropdown from './NotificationDropdown';
import UserDropdown from './UserDropdown';
import ProjectContextToolbar from './ProjectContextToolbar';
import ApplicationSelectBox from './ApplicationSelectBox';
import Logo from './Logo';
import PipelineGroupSelectBox from './PipelineGroupSelectBox';
import ViewSearchParamsButton from './ViewSearchParamsButton';
import { PerchEnvironmentSelectBox } from './PerchEnvironmentSelectBox';
import PerchGlobalFilters from './PerchGlobalFilters';
import PerchInternalTrafficToggle from './PerchInternalTrafficToggle';
import PerchFailuresOnlyToggle from './PerchFailuresOnlyToggle';
import PipelineSelectBox from './PipelineSelectBox';
import Separator from './Separator';
import { useLocation, useNavigate } from 'react-router-dom';
import { getIcon } from '../../utils';
import { resolveAnalyzeView } from '../TemplatePages/everyarrow/Analyze/analyzeRoutes';
import { isLocalConsoleRoute } from '../../utils/consoleNavigation';

interface ToolbarItemProps {
  toolbarItem: ConsoleZoneObjectModel;
}

const COMPONENT_TEMPLATE_TYPES: Record<string, number> = {
  'grid-button': TEMPLATE_TYPES.GRID_BUTTON,
  'application-select': TEMPLATE_TYPES.APPLICATION_SELECT_BOX,
  'notification-dropdown': TEMPLATE_TYPES.NOTIFICATION_DROPDOWN,
  'perch-global-filters': TEMPLATE_TYPES.PERCH_GLOBAL_FILTERS,
  'view-search-params-button': TEMPLATE_TYPES.VIEW_SEARCH_PARAMS_BUTTON,
  'user-dropdown': TEMPLATE_TYPES.USER_DROPDOWN,
};

const ToolbarRouteButton = ({ toolbarItem }: ToolbarItemProps) => {
  const navigate = useNavigate();
  const Icon = getIcon(toolbarItem.ui_icon || 'MdInfo');

  return (
    <button
      className="toolbar-grid-btn cursor-pointer hover:bg-menu-item p-2 rounded-lg"
      onClick={() =>
        isLocalConsoleRoute(toolbarItem.route_path) &&
        navigate(toolbarItem.route_path)
      }
      type="button"
    >
      <div className="flex flex-col items-center">
        <Icon className="text-3xl" />
        {toolbarItem.name ? (
          <span className="text-center text-xs">{toolbarItem.name}</span>
        ) : null}
      </div>
    </button>
  );
};

const RenderToolbarItem = ({ toolbarItem }: ToolbarItemProps) => {
  if (toolbarItem.component_key_name === 'project-context') return <ProjectContextToolbar />;
  if (toolbarItem.component_key_name === 'perch-internal-traffic-toggle') {
    return <PerchInternalTrafficToggle inverted />;
  }

  if (toolbarItem.component_key_name === 'perch-failures-only-toggle') {
    return <PerchFailuresOnlyToggle />;
  }

  if (toolbarItem.target_kind === 'ROUTE' && toolbarItem.route_path) {
    return <ToolbarRouteButton toolbarItem={toolbarItem} />;
  }

  if (
    toolbarItem.target_kind === 'CAPABILITY_ACTION' &&
    (!toolbarItem.action_target || !toolbarItem.handler_key)
  ) {
    return null;
  }

  const templateType =
    toolbarItem.template_type ??
    COMPONENT_TEMPLATE_TYPES[toolbarItem.component_key_name ?? ''];

  switch (templateType) {
    case TEMPLATE_TYPES.SWITCH:
      return <Switch />;
    case TEMPLATE_TYPES.GRID_BUTTON:
      return <GridButton toolbarItem={toolbarItem} />;
    case TEMPLATE_TYPES.NOTIFICATION_DROPDOWN:
      return <NotificationDropdown toolbarItem={toolbarItem} />;
    case TEMPLATE_TYPES.USER_DROPDOWN:
      return <UserDropdown toolbarItem={toolbarItem} />;
    case TEMPLATE_TYPES.APPLICATION_SELECT_BOX:
      return (
        <ApplicationSelectBox
          toolbarItem={toolbarItem}
          text="Select Application..."
        />
      );
    case TEMPLATE_TYPES.CONSOLE_LOGO:
      return <Logo toolbarItem={toolbarItem} />;
    case TEMPLATE_TYPES.PIPELINE_GROUP_SELECT_BOX:
      return (
        <PipelineGroupSelectBox
          text={toolbarItem.name ?? 'Orchestrations'}
          signal={toolbarItem.signal}
        />
      );
    case TEMPLATE_TYPES.TOOLBAR_SEPARATOR:
      return <Separator />;
    case TEMPLATE_TYPES.PIPELINE_SELECT_BOX:
      return <PipelineSelectBox text={toolbarItem.name ?? 'Pipelines'} />;
    case TEMPLATE_TYPES.VIEW_SEARCH_PARAMS_BUTTON:
      return <ViewSearchParamsButton toolbarItem={toolbarItem} />;
    case TEMPLATE_TYPES.PERCH_ENV_SELECT_BOX:
      return <PerchEnvironmentSelectBox text="Select Environment" />;
    case TEMPLATE_TYPES.PERCH_GLOBAL_FILTERS:
      return <PerchGlobalFilters toolbarItem={toolbarItem} />;
  }

  return <div></div>;
};

const ToolbarItem = ({ toolbarItem }: ToolbarItemProps) => {
  const location = useLocation();
  const isPerchOperationsView =
    (/^\/(analyze|perch)(\/|$)/.test(location.pathname) ||
      location.pathname === '/platform/executions') &&
    resolveAnalyzeView(location.pathname, location.search) === 'calendar';

  if (
    isPerchOperationsView &&
    toolbarItem.component_key_name === 'perch-global-filters'
  ) {
    return null;
  }

  return (
    <div>
      <RenderToolbarItem toolbarItem={toolbarItem} />
    </div>
  );
};

export default ToolbarItem;
