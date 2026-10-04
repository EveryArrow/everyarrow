import {
  Database,
  BarChart2,
  ListTree,
  Workflow,
  Lock,
  Plus,
  Trash2,
  Clock3,
  Play,
  Save,
} from 'lucide-react';
import {
  NavLink,
  useLocation,
  useNavigate,
  useParams,
  useSearchParams,
} from 'react-router-dom';
import { useEffect, useMemo } from 'react';
import { cn } from '../../../../utils';
import {
  Tooltip,
  TooltipContent,
  TooltipProvider,
  TooltipTrigger,
} from '../../../tooltip';
import PipelinesPage from '../Pipelines';
import OrchestrationsPage from '../Orchestrations';
import RunsWorkspace from './Runs';
import { useOrchestration } from '../../../../store/orchestrationStore';
import PipelineGroupSelectBox from '../../../ToolbarRender/PipelineGroupSelectBox';
import PipelineSelectBox from '../../../ToolbarRender/PipelineSelectBox';
import { Button } from '../../../button';
import { emitCustomEvent } from 'react-custom-events';
import { WorkspaceToolbar } from '../../../WorkspaceToolbar';

type PipelinesTab = 'pipelines' | 'orchestration' | 'pipeline-graph' | 'runs';
const WORKSPACE_TAB_PARAM = 'workspace_tab';

const normalizeTab = (value: string | null): PipelinesTab => {
  if (value === 'orchestration') return 'orchestration';
  if (value === 'pipeline-graph') return 'pipeline-graph';
  if (value === 'runs' || value === 'pipeline-logs') return 'runs';
  return 'pipelines';
};

const mapLegacyViewToTab = (view: string | null): PipelinesTab => {
  if (view === 'orchestration') return 'orchestration';
  if (view === 'pipeline-graph') return 'pipeline-graph';
  if (view === 'pipeline-logs') return 'runs';
  return 'pipelines';
};

const isLegacyWorkspaceView = (view: string | null): boolean =>
  view === 'orchestration' ||
  view === 'pipeline-graph' ||
  view === 'pipeline-logs';

export default function PipelinesWorkspace() {
  const [searchParams] = useSearchParams();
  const location = useLocation();
  const navigate = useNavigate();
  const { firstNav, slug } = useParams();
  const { selectedOrchestration } = useOrchestration();

  const currentTab = normalizeTab(
    searchParams.get(WORKSPACE_TAB_PARAM) ??
      mapLegacyViewToTab(searchParams.get('view'))
  );

  useEffect(() => {
    const legacyView = searchParams.get('view');
    const hasLegacyWorkspaceView = isLegacyWorkspaceView(legacyView);
    const hasTab = searchParams.has(WORKSPACE_TAB_PARAM);
    const shouldNormalizeRoute = firstNav === 'orchestrations';
    const shouldMigrateLegacyView =
      shouldNormalizeRoute || hasLegacyWorkspaceView || !hasTab;

    if (
      !shouldMigrateLegacyView ||
      (hasTab && !shouldNormalizeRoute && !hasLegacyWorkspaceView)
    ) {
      return;
    }

    const nextParams = new URLSearchParams(searchParams);
    if (hasLegacyWorkspaceView) {
      nextParams.delete('view');
    }

    nextParams.set(
      WORKSPACE_TAB_PARAM,
      hasLegacyWorkspaceView ? mapLegacyViewToTab(legacyView) : currentTab
    );

    const basePath = slug ? `/builder/${slug}/pipelines` : '/pipelines';
    const nextUrl = `${basePath}?${nextParams.toString()}`;
    const currentUrl = `${location.pathname}${location.search}`;

    if (currentUrl === nextUrl) {
      return;
    }

    navigate(nextUrl, { replace: true });
  }, [
    currentTab,
    firstNav,
    location.pathname,
    location.search,
    navigate,
    searchParams,
    slug,
  ]);

  const buildTo = (nextTab: PipelinesTab) => {
    const nextParams = new URLSearchParams(searchParams);
    nextParams.delete('view');
    nextParams.set(WORKSPACE_TAB_PARAM, nextTab);
    return `?${nextParams.toString()}`;
  };

  const tabs = useMemo(
    () => [
      {
        key: 'pipelines' as const,
        name: 'Pipelines',
        to: buildTo('pipelines'),
        icon: <Workflow className="h-4 w-4 mr-2" />,
        disabled: false,
      },
      {
        key: 'orchestration' as const,
        name: 'Orchestration',
        to: buildTo('orchestration'),
        icon: <Database className="h-4 w-4 mr-2" />,
        disabled: false,
      },
      {
        key: 'pipeline-graph' as const,
        name: 'Pipeline Graph',
        to: buildTo('pipeline-graph'),
        icon: <BarChart2 className="h-4 w-4 mr-2" />,
        disabled: !selectedOrchestration,
      },
      {
        key: 'runs' as const,
        name: 'Runs',
        to: buildTo('runs'),
        icon: <ListTree className="h-4 w-4 mr-2" />,
        disabled: !selectedOrchestration,
      },
    ],
    [searchParams, selectedOrchestration]
  );

  const showOrchestrationActions =
    currentTab === 'orchestration' ||
    currentTab === 'pipeline-graph' ||
    currentTab === 'runs';

  const showPipelineActions = currentTab === 'pipelines';

  const workspaceActions = useMemo(() => {
    if (showOrchestrationActions) {
      return [
        {
          key: 'new-orchestration',
          label: 'New',
          icon: Plus,
          onClick: () => emitCustomEvent('onOrchestrationNewButtonClick'),
          variant: 'default' as const,
        },
        {
          key: 'delete-orchestration',
          label: 'Delete',
          icon: Trash2,
          onClick: () => emitCustomEvent('onOrchestrationDeleteButtonClick'),
          variant: 'outline' as const,
          disabled: !selectedOrchestration,
        },
        {
          key: 'schedule-orchestration',
          label: 'Schedule',
          icon: Clock3,
          onClick: () => emitCustomEvent('onOrchestrationScheduleButtonClick'),
          variant: 'outline' as const,
          disabled: !selectedOrchestration,
        },
        {
          key: 'start-orchestration',
          label: 'Start',
          icon: Play,
          onClick: () => emitCustomEvent('onOrchestrationStartButtonClick'),
          variant: 'outline' as const,
          disabled: !selectedOrchestration,
        },
      ];
    }

    return [
      {
        key: 'new-pipeline',
        label: 'New',
        icon: Plus,
        onClick: () => emitCustomEvent('onPipelineNewButtonClick'),
        variant: 'default' as const,
      },
      {
        key: 'save-pipeline',
        label: 'Save',
        icon: Save,
        onClick: () => emitCustomEvent('onPipelineSaveButtonClick'),
        variant: 'outline' as const,
      },
      {
        key: 'delete-pipeline',
        label: 'Delete',
        icon: Trash2,
        onClick: () => emitCustomEvent('onPipelineDeleteButtonClick'),
        variant: 'outline' as const,
      },
      {
        key: 'start-pipeline',
        label: 'Start',
        icon: Play,
        onClick: () => emitCustomEvent('onPipelineStartButtonClick'),
        variant: 'outline' as const,
      },
    ];
  }, [selectedOrchestration, showOrchestrationActions]);

  const renderContent = () => {
    if (currentTab === 'pipelines') {
      return <PipelinesPage />;
    }

    if (currentTab === 'runs') {
      return <RunsWorkspace />;
    }

    return <OrchestrationsPage embedded forcedView={currentTab} />;
  };

  return (
    <>
      <WorkspaceToolbar
        primary={
          <>
            <PipelineGroupSelectBox className="w-[280px] shrink-0 border-slate-500 bg-white text-slate-900" />
            {showPipelineActions && (
              <PipelineSelectBox className="w-[320px] shrink-0 border-slate-500 bg-white text-slate-900" />
            )}
          </>
        }
      >
        {workspaceActions.map((action) => {
          const Icon = action.icon;

          return (
            <Button
              key={action.key}
              variant={action.variant}
              size="sm"
              onClick={action.onClick}
              disabled={'disabled' in action ? action.disabled : false}
              className={cn(
                'h-10 min-w-[108px] shrink-0 gap-2 border-slate-500 px-4',
                action.variant === 'default'
                  ? 'bg-[#FF9935] text-white hover:bg-[#e7882d]'
                  : 'bg-transparent text-white hover:bg-white/10 hover:text-white'
              )}
            >
              <Icon className="h-4 w-4" />
              {action.label}
            </Button>
          );
        })}
      </WorkspaceToolbar>

      <div className="border-b border-slate-200 bg-white">
        <nav className="flex -mb-px px-4">
          <TooltipProvider>
            {tabs.map((tab) => {
              const active = currentTab === tab.key;

              return (
                <Tooltip key={tab.key} delayDuration={300}>
                  <TooltipTrigger asChild>
                    <div className="relative">
                      {tab.disabled ? (
                        <div
                          className={cn(
                            'flex items-center px-6 py-3 text-sm font-medium transition-colors border-b-2 whitespace-nowrap',
                            'border-transparent text-slate-400 cursor-not-allowed'
                          )}
                        >
                          {tab.icon}
                          {tab.name}
                          <Lock className="h-3 w-3 ml-1 text-slate-400" />
                        </div>
                      ) : (
                        <NavLink
                          to={tab.to}
                          className={cn(
                            'flex items-center px-6 py-3 text-sm font-medium transition-colors border-b-2 whitespace-nowrap',
                            active
                              ? 'border-orange-500 text-orange-600'
                              : 'border-transparent text-slate-500 hover:text-slate-700 hover:border-slate-300'
                          )}
                        >
                          {tab.icon}
                          {tab.name}
                        </NavLink>
                      )}
                    </div>
                  </TooltipTrigger>
                  {tab.disabled && (
                    <TooltipContent side="bottom">
                      <p>Select an orchestration first</p>
                    </TooltipContent>
                  )}
                </Tooltip>
              );
            })}
          </TooltipProvider>
        </nav>
      </div>

      <div className="flex-1 overflow-hidden">{renderContent()}</div>
    </>
  );
}
