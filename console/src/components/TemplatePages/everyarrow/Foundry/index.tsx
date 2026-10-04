import { plannedFoundryFunctions } from './resourceFunctionCapabilities';
import ProjectContextLabel from '../../../ProjectContextLabel';
import { useWarnBeforeLeaving } from '../../../../projects/useWarnBeforeLeaving';
import { useActiveProjectId } from '../../../../projects/useActiveProjectId';
import { ServicesStep } from './ServicesStep';
import { ProcedureSummary } from './ProcedureSummary';
import { resourceRelationships, servicePlanLabels } from './servicePlan';
import { ownedTablesForConnection } from './ownedTables';
import { buildServer } from '../../../../utils';
import { FoundryRenameDialog } from './FoundryRenameDialog';
import { FoundrySurfaceList } from './FoundrySurfaceList';
import { ModelTableFunctions, modelFunctions } from './ModelTableFunctions';
import { configuredTableFunctions, type SoftDeleteColumns } from './softDeleteConfiguration';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useSWRConfig } from 'swr';
import { toast } from 'sonner';
import {
  ArrowLeft,
  ArrowRight,
  AlertTriangle,
  Database,
  Loader2,
  RefreshCw,
  Table,
} from 'lucide-react';
import SelectServer from '../../../SelectServer';
import CircularProgressGauge from '../../../CircularProgressGauge';
import ServerDetails from '../../../ServerDetails';
import type { SupportedServer } from '../../../../models/everyarrow/SupportedServer';
import type { Resource } from '../../../../models/everyarrow/Resource';
import { createCustomerServer } from '../utils';
import {
  createFoundryProject,
  deleteFoundrySurface,
  API_BUILDER_SERVICES,
  type FoundryProjectOverview,
  generateFoundryApi,
  useFoundryPostmanCollection,
  useFoundryProject,
  useFoundryProjectEndpoints,
  useFoundryProjectEndpoint,
  useFoundryProjects,
} from '../../../../hooks/useFoundryConsole';
import { getRuntimeConfig } from '../../../../config/runtimeConfig';
import { useModels } from '../../../../hooks/useModelsConsole';
import {
  modelDialectLabel,
  modelSourceLabel,
} from '../../../../models/everyarrow/ModelDisplay';
import { MODELS_FEATURE_ENABLED } from '../../../../modules/consoleModules';
import { useProject } from '../../../../projects/useProjects';
import PostmanViewer from './PostmanViewer';
import FoundryRequestResults from './FoundryRequestResults';
import FoundryEndpointDefinition, { findFoundryEndpoint, findFoundryRequest } from './FoundryEndpointDefinition';
import ServerResources, {
  ResourceFunctionDetail,
  foundryResourceKey,

} from '../../../FoundryServerResources';
import {
  buildFoundryProjectRoutePrefix,
  normalizeFoundryPostmanCollection,
} from './foundryRoutes';
import {
  getPostgresIdentifierError,
  isValidPostgresIdentifier,
  POSTGRES_IDENTIFIER_MAX_LENGTH,
} from './foundryIdentifiers';
import {
  DEFAULT_FUNCTIONS,

  FunctionType,
  getEffectiveFunctions,
} from './functionTypes';
import { rememberActiveProject } from '../../../../projects/activeProject';
import {
  buildFoundrySearch,
  createdFoundrySurface,
  canonicalFoundryProjectId,
  isUnconfiguredFoundryProject,
  type FoundryView,
} from '../../../../projects/foundryProjectScope';
import { FoundryToolbarBindings } from './FoundryToolbarBindings';
import { downloadFoundryPostman } from './downloadFoundryPostman';
import { completeFoundryGeneration } from './foundryGenerationCompletion';

const DATABASE_ONLY_MESSAGE = 'API Builder projects currently support database connections only.';
const POSTGRES_ONLY_MESSAGE =
  'Live API Builder generation currently supports PostgreSQL source servers only. Use a PostgreSQL server or start from a detached data model.';
const MODEL_SOURCE_MESSAGE =
  'DataModel-backed API Builder projects generate APIs from a detached schema definition. You will still choose a PostgreSQL target connection where Event Manager can materialize the schema and create functions.';
const MODEL_TARGET_MESSAGE =
  'Choose the PostgreSQL connection where Event Manager should materialize this model and create callable backend functions.';

function isDatabaseSupportedServer(server: SupportedServer) {
  return server.type === 'Database';
}

function isFoundryPermissionError(message: string | null | undefined) {
  return Boolean(
    message &&
      /permission denied|insufficient privilege|create function privileges|not authorized|must be owner/i.test(
        message
      )
  );
}

function foundryErrorTitle(message: string | null | undefined) {
  return isFoundryPermissionError(message)
    ? 'The connection user does not have the required database permissions'
    : 'API Builder could not generate this project';
}

function foundryErrorGuidance(message: string | null | undefined) {
  return isFoundryPermissionError(message)
    ? 'Grant the connection user USAGE and CREATE on the target schema (and any trigger-required schemas), then test the connection and retry generation.'
    : 'Review the error details, correct the connection or project configuration, and retry generation.';
}

type FoundrySourceMode = 'connection' | 'model';

function slugifyFoundryValue(value: string) {
  return value
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '');
}

function isUuidLike(value: string) {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(
    value
  );
}

function FoundryProjects({ projects, isLoading, onCreate, onOpenProject }: {
  projects: FoundryProjectOverview[];
  isLoading: boolean;
  onCreate: (projectId?: string) => void;
  onOpenProject: (projectId: string, surfaceId?: string) => void;
}) {
  const { mutate } = useSWRConfig();
  const [selectedProjectId, setSelectedProjectId] = useState<string | null>(null);
  const [selectedSurfaceId, setSelectedSurfaceId] = useState<string | null>(null);
  const [isDeleting, setIsDeleting] = useState(false);
  const [isRetrying, setIsRetrying] = useState(false);
  const [isEditingSurface, setIsEditingSurface] = useState(false);
  const { data: selectedCollection } = useFoundryPostmanCollection(selectedSurfaceId ? selectedProjectId ?? undefined : undefined, false, selectedSurfaceId ?? undefined);
  const selectedProject = projects.find(project => project.id === selectedProjectId);
  const selectedSurface = selectedProject?.surfaces.find(surface => surface.surface_id === selectedSurfaceId);

  const handleDelete = async () => {
    if (!selectedProject || !selectedSurface || !window.confirm(`Delete API surface "${selectedSurface.surface_name}"?`)) return;
    setIsDeleting(true);
    try {
      await deleteFoundrySurface(selectedProject.id, selectedSurface.surface_id, mutate);
      await mutate(key => Array.isArray(key) && key[0] === API_BUILDER_SERVICES.listProjects);
      setSelectedProjectId(null);
      setSelectedSurfaceId(null);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Failed to delete API surface.');
    } finally { setIsDeleting(false); }
  };
  const handleRetry = async () => {
    if (!selectedProject || !selectedSurface) return;
    setIsRetrying(true);
    try {
      await generateFoundryApi(selectedProject.id, selectedSurface.surface_id);
      await mutate(key => Array.isArray(key) && key[0] === API_BUILDER_SERVICES.listProjects);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Failed to retry generation.');
    } finally { setIsRetrying(false); }
  };
  return <>
    <FoundryToolbarBindings onNew={() => onCreate(selectedProject?.id ?? (projects.length === 1 ? projects[0].id : undefined))}
      onEdit={selectedSurface ? () => setIsEditingSurface(true) : undefined}
      onDelete={selectedSurface && !isDeleting ? handleDelete : undefined}
      onDownload={selectedSurface && selectedCollection ? () => downloadFoundryPostman(selectedCollection, selectedSurface.surface_name) : undefined} />
    {isEditingSurface && selectedProject && selectedSurface && <FoundryRenameDialog
      target={{ projectId: selectedProject.id, surfaceId: selectedSurface.surface_id, name: selectedSurface.surface_name, description: selectedSurface.description ?? '' }}
      onClose={() => setIsEditingSurface(false)}
      onSaved={() => { void mutate(key => Array.isArray(key) && key[0] === API_BUILDER_SERVICES.listProjects); }} />}
    <div className="space-y-6 p-8">
      <h1 className="text-2xl font-semibold">API Surface Builder</h1>
      {isLoading && <Loader2 className="h-8 w-8 animate-spin" />}
      {!isLoading && projects.length === 0 && <p>No API surfaces configured. Use New in the toolbar.</p>}
      {selectedSurface?.status === 'error' && <button disabled={isRetrying} onClick={handleRetry}>Retry generation</button>}
      <FoundrySurfaceList projects={projects} selectedSurfaceId={selectedSurfaceId}
        onSelectSurface={(id, surface) => { setSelectedProjectId(id); setSelectedSurfaceId(surface); }}
        onOpen={onOpenProject} />
    </div>
  </>;
}
function FoundryNewProject({
  platformProjectId,
  onCancel,
  onOpenProject,
}: {
  platformProjectId?: string;
  onCancel: () => void;
  onOpenProject: (projectId: string, surfaceId?: string) => void;
}) {
  const { mutate } = useSWRConfig();
  const [wizardSearch, setWizardSearch] = useSearchParams();
  const [visitedSteps, setVisitedSteps] = useState<ReadonlySet<number>>(
    () => new Set([0])
  );
  const requestedStep = Number(wizardSearch.get('step') ?? 0);
  const step = visitedSteps.has(requestedStep) ? requestedStep : 0;
  const stepContentRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (stepContentRef.current) stepContentRef.current.scrollTop = 0;
  }, [step]);
  const [supportedServer, setSupportedServer] = useState<SupportedServer | null>(null);
  const [serverName, setServerName] = useState<string | null>(null);
  const [serverId, setServerId] = useState<number | null>(null);
  const surfaceOverview = useFoundryProjects(platformProjectId);
  const unavailableTables = useMemo(() => ownedTablesForConnection(
    surfaceOverview.data?.find(project => project.id === platformProjectId)?.surfaces || [], serverId
  ), [surfaceOverview.data, platformProjectId, serverId]);

  const [serverConnectionDetails, setServerConnectionDetails] = useState<Record<string, string>>({});
  const [usingExistingServer, setUsingExistingServer] = useState(false);
  const [serverTested, setServerTested] = useState(false);
  const [selectedResources, setSelectedResources] = useState<Resource[]>([]);
  const [sourceMode, setSourceMode] = useState<FoundrySourceMode>('connection');
  const [selectedModelId, setSelectedModelId] = useState<string | null>(null);
  const [excludedModelTables, setExcludedModelTables] = useState<string[]>([]);
  useEffect(() => { setExcludedModelTables([]); }, [selectedModelId]);
  const [materializationSchema, setMaterializationSchema] = useState('');
  const [globalFunctions, setGlobalFunctions] = useState<FunctionType[]>([...DEFAULT_FUNCTIONS]);
  const [tableFunctionOverrides, setTableFunctionOverrides] = useState<
    Record<string, FunctionType[]>
  >({});
  const [softDeleteColumns, setSoftDeleteColumns] = useState<Record<string, SoftDeleteColumns>>({});
  const handleSoftDeleteChange = useCallback((table: string, columns: SoftDeleteColumns) => {
    setSoftDeleteColumns(previous => ({ ...previous, [table]: columns }));
  }, []);
  const handleTableFunctionsChange = useCallback(
    (tableName: string, functions: FunctionType[]) => {
      setTableFunctionOverrides((previous) => ({
        ...previous,
        [tableName]: functions,
      }));
    },
    []
  );
  const foundryFunctionConfig = useMemo(
    () => ({
      globalFunctions,
      tableFunctionOverrides,
      onTableFunctionsChange: handleTableFunctionsChange,
      softDeleteColumns,
      onSoftDeleteChange: handleSoftDeleteChange,
    }),
    [globalFunctions, handleTableFunctionsChange, tableFunctionOverrides, softDeleteColumns, handleSoftDeleteChange]
  );
  const [isGenerating, setIsGenerating] = useState(false);
  const [generationProjectId, setGenerationProjectId] = useState<string | null>(null);
  const [generationSurfaceId, setGenerationSurfaceId] = useState<string | null>(null);
  const [generationPhase, setGenerationPhase] = useState<string | null>(null);
  const generationProgressRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (isGenerating) generationProgressRef.current?.scrollIntoView({ block: 'center', behavior: 'smooth' });
  }, [isGenerating]);
  const [generationError, setGenerationError] = useState<string | null>(null);
  const { data: allModels = [] } = useModels(MODELS_FEATURE_ENABLED);
  const {
    data: platformProject,
    error: platformProjectError,
    isLoading: isPlatformProjectLoading,
  } = useProject(platformProjectId);
  const projectName = platformProject?.name ?? '';
  const [surfaceName, setSurfaceName] = useState('');
  useWarnBeforeLeaving(true);
  const [surfaceDescription, setSurfaceDescription] = useState('');

  const usingModelSource = sourceMode === 'model';
  const steps = usingModelSource
    ? ['API surface', 'Model', 'Runtime Target', 'Materialize', 'Services', 'Review & Generate']
    : ['API surface', 'Connection', 'Tables', 'Services', 'Review & Generate'];
  const resourceStep = usingModelSource ? 3 : 2;
  const servicesStep = resourceStep + 1;
  const reviewStep = steps.length - 1;
  const goToStep = useCallback((nextStep: number) => {
    setVisitedSteps((previous) => {
      if (previous.has(nextStep)) return previous;
      const next = new Set(previous);
      next.add(nextStep);
      return next;
    });
    setWizardSearch(previous => {
      const next = new URLSearchParams(previous);
      if (nextStep === 0) next.delete('step');
      else next.set('step', String(nextStep));
      return next;
    });
  }, [setWizardSearch]);
  const isDatabaseServer = supportedServer?.type === 'Database';
  const isPostgresServer =
    !!supportedServer &&
    /postgres/i.test(
      [
        supportedServer.name,
        supportedServer.type,
      ]
        .filter(Boolean)
        .join(' ')
    );
  const availableModels = useMemo(
    () => allModels.filter((model) => model.validation_status === 'valid'),
    [allModels]
  );
  const selectedModel =
    availableModels.find((model) => model.id === selectedModelId) || null;
  const selectedModelTables = (selectedModel?.model_definition.tables ?? [])
    .filter(table => !excludedModelTables.includes(table.full_name));
  const serviceTables = usingModelSource
    ? selectedModelTables.map(table => ({ key: table.full_name,
        functions: modelFunctions(table, getEffectiveFunctions(table.full_name, globalFunctions, tableFunctionOverrides)),
        relationships: table.foreign_keys }))
    : selectedResources.map(resource => ({ key: foundryResourceKey(resource),
        functions: plannedFoundryFunctions(resource, getEffectiveFunctions(foundryResourceKey(resource), globalFunctions, tableFunctionOverrides)),
        relationships: resourceRelationships(resource.resourceProperties.relationships) }));
  const suggestedMaterializationSchema = useMemo(() => {
    const projectSlug = slugifyFoundryValue(projectName || 'project');
    const modelSlug = slugifyFoundryValue(selectedModel?.name || 'model');
    return `fdm_${projectSlug}_${modelSlug}`.slice(0, 63);
  }, [projectName, selectedModel?.name]);

  const effectiveMaterializationSchema = materializationSchema.trim() || suggestedMaterializationSchema;
  const materializationSchemaError = getPostgresIdentifierError(materializationSchema.trim());

  const handleSourceModeChange = (mode: FoundrySourceMode) => {
    if (mode === 'model' && !MODELS_FEATURE_ENABLED) {
      return;
    }
    setSourceMode(mode);
    goToStep(1);
    setSelectedResources([]);
    setServerTested(false);
    if (mode === 'connection') {
      setSelectedModelId(null);
      setMaterializationSchema('');
    }
  };

  const canProceed = () => {
    switch (step) {
      case 0:
        return Boolean(
          platformProjectId && surfaceName.trim() &&
            projectName.trim().length > 0 &&
            !isPlatformProjectLoading &&
            !platformProjectError
        );
      case 1:
        if (usingModelSource) {
          return Boolean(selectedModel);
        }
        return Boolean(
          supportedServer && isDatabaseServer && isPostgresServer &&
            (usingExistingServer ? serverId : serverName && serverTested)
        );
      case 2:
        if (usingModelSource) {
          return usingExistingServer
            ? Boolean(serverId && supportedServer && serverName && isDatabaseServer && isPostgresServer)
            : Boolean(serverName && supportedServer && isDatabaseServer && isPostgresServer && serverTested);
        }
        return selectedResources.length > 0;
      case 3:
        if (usingModelSource) {
          return Boolean(
            selectedModel &&
              supportedServer &&
              serverName &&
              isPostgresServer &&
              isDatabaseServer &&
              isValidPostgresIdentifier(effectiveMaterializationSchema)
          );
        }
        return true;
      default:
        return true;
    }
  };

  const validateServicePlan = () => {
    for (const table of serviceTables) {
      configuredTableFunctions(table.key, table.functions, softDeleteColumns[table.key]);
    }
  };
  const next = () => {
    if (step === servicesStep) {
      try {
        validateServicePlan();
      } catch (error) {
        toast.error(error instanceof Error ? error.message : 'Check the selected services.');
        return;
      }
    }
    if (!canProceed()) {
      if (step === resourceStep && !usingModelSource) {
        toast.error('Select at least one available table. Tables assigned to another API surface cannot be selected.');
        return;
      }
      if (step === 1 && !usingModelSource && supportedServer && !isDatabaseServer) {
        toast.error(DATABASE_ONLY_MESSAGE);
        return;
      }
      if (step === 1 && !usingModelSource && supportedServer && !isPostgresServer) {
        toast.error(POSTGRES_ONLY_MESSAGE);
        return;
      }
      if (step === 1 && usingModelSource) {
        toast.error('Please select a validated data model before continuing.');
        return;
      }
      if (step === 2 && usingModelSource && supportedServer && !isDatabaseServer) {
        toast.error(DATABASE_ONLY_MESSAGE);
        return;
      }
      if (step === 2 && usingModelSource && supportedServer && !isPostgresServer) {
        toast.error('Model-backed API Builder projects currently require a PostgreSQL materialization target.');
        return;
      }
      if (step === 3 && usingModelSource && materializationSchemaError) {
        toast.error(materializationSchemaError);
        return;
      }
      toast.error('Please complete the current step before continuing.');
      return;
    }
    goToStep(Math.min(step + 1, steps.length - 1));
  };

  const previous = () => goToStep(Math.max(step - 1, 0));

  const handleGenerate = async () => {
    if (!usingModelSource && (!supportedServer || !serverName)) {
      toast.error('Connection details are incomplete.');
      return;
    }
    if (usingModelSource && !selectedModel) {
      toast.error('Please select a model to continue.');
      return;
    }
    if (usingModelSource && (!supportedServer || !serverName)) {
      toast.error('Please choose a PostgreSQL materialization target.');
      return;
    }
    if (usingModelSource && !isValidPostgresIdentifier(effectiveMaterializationSchema)) {
      toast.error(
        materializationSchemaError || 'Enter a valid PostgreSQL schema name.'
      );
      return;
    }
    if (!usingModelSource && selectedResources.length === 0) {
      toast.error('Select at least one table before generating APIs.');
      return;
    }

    setGenerationError(null);

    try {
      const schemas = [
        ...new Set(
          selectedResources.map(
            (resource) => resource.resourceProperties?.schema || 'public'
          )
        ),
      ];
      const tables = selectedResources.map(foundryResourceKey);
      if (usingModelSource && selectedModelTables.length === 0) {
        throw new Error('Select at least one model table before generating APIs.');
      }
      validateServicePlan();
      const tableFunctions = usingModelSource ? Object.fromEntries(selectedModelTables.map(table => [
        table.name, configuredTableFunctions(table.full_name, modelFunctions(table,
          tableFunctionOverrides[table.full_name] ?? globalFunctions), softDeleteColumns[table.full_name]),
      ])) : Object.fromEntries(
        selectedResources.map((resource) => [
          foundryResourceKey(resource),
          configuredTableFunctions(foundryResourceKey(resource), plannedFoundryFunctions(
            resource,
            getEffectiveFunctions(
              foundryResourceKey(resource),
              globalFunctions,
              tableFunctionOverrides
            )
          ), softDeleteColumns[foundryResourceKey(resource)]),
        ])
      );

      setIsGenerating(true);
      let customerServerId = serverId;

      if (!usingExistingServer) {
        if (!supportedServer || !serverName) throw new Error('Select a supported database server.');
        setGenerationPhase('Creating database connection...');
        customerServerId = await createCustomerServer(
          supportedServer,
          serverName,
          serverConnectionDetails
        );
        if (customerServerId) {
          setServerId(customerServerId);
          setUsingExistingServer(true);
        }
      }

      if (!customerServerId) {
        return;
      }

      let projectId = generationProjectId;
      let surfaceId = generationSurfaceId;
      if (!projectId) {
        setGenerationPhase('Creating API Builder project...');
        const result = await createFoundryProject({
          ...(platformProjectId ? { project_id: platformProjectId } : {}),
          project_name: projectName,
          surface_name: surfaceName,
          description: surfaceDescription,
          ...(usingModelSource
            ? {
                ...(selectedModel ? { model_id: selectedModel.id } : {}),
                selected_tables: selectedModelTables.map(table => table.name),
                table_functions: tableFunctions,
                customer_server_id: customerServerId,
                ...(materializationSchema.trim() ? { schema: materializationSchema.trim() } : {}),
              }
            : {
                customer_server_id: customerServerId,
                schema: schemas[0],
                selected_tables: tables,
                table_functions: tableFunctions,
              }),
        });
        const created = createdFoundrySurface(result);
        projectId = created.projectId;
        surfaceId = created.surfaceId;
        setGenerationProjectId(projectId);
        setGenerationSurfaceId(surfaceId);
      }

      if (!projectId || !surfaceId) {
        throw new Error('Surface creation did not return project and surface IDs.');
      }
      setGenerationPhase('Starting API generation...');
      await generateFoundryApi(projectId, surfaceId);

      setGenerationPhase('Loading generated APIs...');
      await completeFoundryGeneration({
        projectId,
        openProject: (id) => onOpenProject(id, surfaceId),
        refreshProjects: () =>
          mutate(
            (key) =>
              Array.isArray(key) &&
              key[0] === API_BUILDER_SERVICES.listProjects
          ),
      });
      toast.success(`APIs generated for "${projectName}".`);
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Generation failed';
      setGenerationError(message);
      toast.error(message);
    } finally {
      setIsGenerating(false);
      setGenerationPhase(null);
    }
  };

  return (
    <div
      className="flex h-full flex-col"
      data-foundry-wizard
      onKeyDown={(event) => {
        if (event.key !== 'Enter' || event.defaultPrevented || event.repeat ||
            event.nativeEvent.isComposing || event.keyCode === 229 ||
            event.altKey || event.ctrlKey || event.metaKey || event.shiftKey ||
            isGenerating || step === reviewStep) return;
        const target = event.target;
        if (!(target instanceof HTMLElement) || !event.currentTarget.contains(target) ||
            target.closest('button, a, textarea, select, [contenteditable="true"], [role="button"], [role="combobox"], [role="listbox"], [role="grid"], [role="dialog"], .tabulator, input[type="checkbox"], input[type="radio"], input[type="file"]')) return;
        event.preventDefault();
        next();
      }}
    >
      <FoundryToolbarBindings />
      <div className="border-b border-border bg-card px-8 pb-4 pt-6">
        <div className="mb-2 flex items-center gap-2">
          <button
            type="button"
            onClick={step === 0 ? onCancel : previous}
            disabled={isGenerating}
            className="flex items-center gap-1 text-sm text-muted-foreground transition-colors hover:text-foreground"
          >
            <ArrowLeft className="h-4 w-4" />
            Back
          </button>
        </div>
        <h1 className="text-xl font-semibold">New API Surface</h1>
        <div className="mt-1"><ProjectContextLabel projectId={platformProjectId} /></div>
        <div className="mt-4 flex flex-wrap items-center gap-3 text-xs text-muted-foreground">
          {steps.map((label, index) => (
            <div key={label} className="flex items-center gap-3">
              <div
                className={`flex h-7 w-7 items-center justify-center rounded-full border text-xs font-medium ${
                  index <= step
                    ? 'border-[#FF9935] bg-[#FF9935] text-white'
                    : 'border-border bg-white text-muted-foreground'
                }`}
              >
                {index + 1}
              </div>
              <span>{label}</span>
              {index < steps.length - 1 && <ArrowRight className="h-3 w-3" />}
            </div>
          ))}
        </div>
      </div>

      <div ref={stepContentRef} className="flex-1 overflow-y-auto px-8 py-6 pb-28">
        {visitedSteps.has(0) && (
          <div hidden={step !== 0} className="max-w-xl space-y-4">
            <div>
              <label className="mb-1 block text-sm font-medium">API surface name</label>
              <input
                autoFocus
                value={surfaceName}
                onChange={event => setSurfaceName(event.target.value)}
                placeholder="API surface name"
                className="w-full rounded-md border border-input bg-background px-3 py-2 text-sm"
              />
              <p className="mt-1 text-xs text-muted-foreground">
                Project: {projectName}
              </p>
              {platformProjectError && (
                <p className="mt-1 text-xs text-red-700" role="alert">
                  The EveryArrow project could not be loaded. Return to Projects and reopen it.
                </p>
              )}
            </div>
            <div>
              <label className="mb-1 block text-sm font-medium">
                Description <span className="font-normal text-muted-foreground">(optional)</span>
              </label>
              <textarea
                value={surfaceDescription}
                onChange={event => setSurfaceDescription(event.target.value)}
                rows={4}
                className="w-full resize-none rounded-md border border-input bg-background px-3 py-2 text-sm"
              />
            </div>
          </div>
        )}

        {visitedSteps.has(1) && (
          <div hidden={step !== 1}>
            <p className="mb-4 text-sm text-muted-foreground">
              Reuse an existing database connection or create a new one.
            </p>
            {MODELS_FEATURE_ENABLED && (
              <div className="mb-4 inline-flex rounded-md border border-border bg-muted/30 p-1">
                <button
                  type="button"
                  onClick={() => handleSourceModeChange('connection')}
                  className={`rounded px-3 py-1.5 text-sm ${
                    sourceMode === 'connection'
                      ? 'bg-white text-foreground shadow-sm'
                      : 'text-muted-foreground'
                  }`}
                >
                  Connection
                </button>
                <button
                  type="button"
                  onClick={() => handleSourceModeChange('model')}
                  className={`rounded px-3 py-1.5 text-sm ${
                    sourceMode === 'model'
                      ? 'bg-white text-foreground shadow-sm'
                      : 'text-muted-foreground'
                  }`}
                >
                  Model
                </button>
              </div>
            )}
            <div className="rounded-xl border border-border bg-card">
              <div className="max-h-[62vh] overflow-y-auto p-4">
                {usingModelSource ? (
                  <div className="space-y-4">
                    <p className="text-sm text-muted-foreground">{MODEL_SOURCE_MESSAGE}</p>
                    <div>
                      <label className="mb-2 block text-sm font-medium">Data model</label>
                      <select
                        value={selectedModelId || ''}
                        onChange={(event) => setSelectedModelId(event.target.value || null)}
                        className="w-full rounded-md border border-input bg-background px-3 py-2 text-sm focus:border-[#FF9935] focus:outline-none focus:ring-2 focus:ring-[#FF9935]/40"
                      >
                        <option value="">Select a model...</option>
                        {availableModels.map((model) => (
                          <option key={model.id} value={model.id}>
                            {model.name} ({model.table_count} tables)
                          </option>
                        ))}
                      </select>
                    </div>
                    {selectedModel && (
                      <div className="space-y-4 rounded-lg border border-border bg-muted/20 p-4 text-sm">
                        <div>
                          <div className="font-medium text-foreground">{selectedModel.name}</div>
                          <div className="mt-1 text-muted-foreground">
                            {modelDialectLabel(selectedModel.dialect)} · {selectedModel.table_count} tables · {selectedModel.relationship_count} relationships
                          </div>
                          {selectedModel.description && (
                            <div className="mt-2 text-muted-foreground">{selectedModel.description}</div>
                          )}
                        </div>
                        <div className="grid gap-3 md:grid-cols-3">
                          <div className="rounded-lg border border-border bg-white px-3 py-3">
                            <div className="text-[11px] uppercase tracking-wide text-muted-foreground">Source</div>
                            <div className="mt-1 font-medium text-foreground">
                              {modelSourceLabel(
                                selectedModel.model_kind,
                                selectedModel.model_definition?.source_kind
                              )}
                            </div>
                          </div>
                          <div className="rounded-lg border border-border bg-white px-3 py-3">
                            <div className="text-[11px] uppercase tracking-wide text-muted-foreground">Validation</div>
                            <div className="mt-1 font-medium capitalize text-foreground">
                              {selectedModel.validation_status}
                            </div>
                          </div>
                          <div className="rounded-lg border border-border bg-white px-3 py-3">
                            <div className="text-[11px] uppercase tracking-wide text-muted-foreground">Event Manager target</div>
                            <div className="mt-1 font-medium text-foreground">PostgreSQL runtime connection</div>
                          </div>
                        </div>
                      </div>
                    )}
                  </div>
                ) : (
                  <SelectServer
                    supportedServerFilter={isDatabaseSupportedServer}
                    supportedServer={supportedServer}
                    serverConnectionDetails={serverConnectionDetails}
                    serverId={serverId}
                    serverName={serverName}
                    updateSupportedServer={setSupportedServer}
                    updateServerConnectionDetails={setServerConnectionDetails}
                    updateServerId={setServerId}
                    updateServerName={setServerName}
                    updateUsingExistingServer={setUsingExistingServer}
                    updateServerTested={setServerTested}
                  />
                )}
              </div>
            </div>
            {!usingModelSource && !usingExistingServer && supportedServer && (
              <ServerDetails
                supportedServer={supportedServer}
                serverName={serverName}
                serverConnectionDetails={serverConnectionDetails}
                updateServerName={setServerName}
                updateServerConnectionDetails={setServerConnectionDetails}
                updateServerTested={setServerTested}
              />
            )}
            {!usingModelSource && supportedServer && !isDatabaseServer && (
              <div className="mt-4 rounded border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-700">
                {DATABASE_ONLY_MESSAGE}
              </div>
            )}
          </div>
        )}

        {usingModelSource && visitedSteps.has(2) && (
          <div hidden={step !== 2}>
            {usingModelSource ? (
              <div>
                <p className="mb-4 text-sm text-muted-foreground">{MODEL_TARGET_MESSAGE}</p>
                <div className="rounded-xl border border-border bg-card">
                  <div className="max-h-[62vh] overflow-y-auto p-4">
                    <SelectServer
                      supportedServerFilter={isDatabaseSupportedServer}
                      supportedServer={supportedServer}
                      serverConnectionDetails={serverConnectionDetails}
                      serverId={serverId}
                      serverName={serverName}
                      updateSupportedServer={setSupportedServer}
                      updateServerConnectionDetails={setServerConnectionDetails}
                      updateServerId={setServerId}
                      updateServerName={setServerName}
                      updateUsingExistingServer={setUsingExistingServer}
                      updateServerTested={setServerTested}
                    />
                  </div>
                </div>
                {supportedServer && !isDatabaseServer && (
                  <div className="mt-4 rounded border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-700">
                    {DATABASE_ONLY_MESSAGE}
                  </div>
                )}
                {supportedServer && isDatabaseServer && !isPostgresServer && (
                  <div className="mt-4 rounded border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-700">
                    Model-backed API Builder projects currently require a PostgreSQL materialization target.
                  </div>
                )}
                {supportedServer && isDatabaseServer && isPostgresServer && (
                  <div className="mt-4 rounded border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-emerald-700">
                    Good target. Event Manager will materialize the model into this PostgreSQL connection and then generate callable APIs from that schema.
                  </div>
                )}
              </div>
            ) : null}
          </div>
        )}

        {visitedSteps.has(resourceStep) && (
          <div hidden={step !== resourceStep}>
            {usingModelSource ? (
              <div className="max-w-4xl space-y-4">
                <div className="rounded-xl border border-border bg-card p-6">
                  <h2 className="text-lg font-medium">Materialization target</h2>
                  <p className="mt-1 text-sm text-muted-foreground">
                    Event Manager will create a schema on the selected PostgreSQL connection, materialize the model tables there, then generate backend functions from that schema.
                  </p>
                  <dl className="mt-4 grid grid-cols-1 gap-3 text-sm md:grid-cols-2">
                    <div>
                      <dt className="text-muted-foreground">Data model</dt>
                      <dd className="font-medium text-foreground">{selectedModel?.name || 'Unknown model'}</dd>
                    </div>
                    <div>
                      <dt className="text-muted-foreground">Target connection</dt>
                      <dd className="font-medium text-foreground">{serverName || 'Not selected'}</dd>
                    </div>
                    <div>
                      <dt className="text-muted-foreground">Dialect</dt>
                      <dd className="font-medium text-foreground">{selectedModel?.dialect || 'Unknown'}</dd>
                    </div>
                    <div>
                      <dt className="text-muted-foreground">Validation</dt>
                      <dd className="font-medium capitalize text-foreground">{selectedModel?.validation_status || 'unknown'}</dd>
                    </div>
                  </dl>
                  <div className="mt-4">
                    <label className="mb-1 block text-sm font-medium">Materialization schema</label>
                    <input
                      value={materializationSchema}
                      onChange={(event) => setMaterializationSchema(event.target.value)}
                      placeholder={`Leave blank to auto-generate, e.g. ${suggestedMaterializationSchema}`}
                      maxLength={POSTGRES_IDENTIFIER_MAX_LENGTH}
                      aria-invalid={Boolean(materializationSchemaError)}
                      aria-describedby="materialization-schema-help"
                      className={`w-full rounded-md border bg-background px-3 py-2 text-sm focus:outline-none focus:ring-2 ${
                        materializationSchemaError
                          ? 'border-red-400 focus:border-red-500 focus:ring-red-200'
                          : 'border-input focus:border-[#FF9935] focus:ring-[#FF9935]/40'
                      }`}
                    />
                    <p
                      id="materialization-schema-help"
                      className={`mt-1 text-xs ${
                        materializationSchemaError ? 'text-red-600' : 'text-muted-foreground'
                      }`}
                    >
                      {materializationSchemaError ||
                        'Optional. Use letters, numbers, and underscores only, or leave blank to generate it automatically.'}
                    </p>
                    <div className="mt-3 rounded-lg border border-border bg-muted/30 px-3 py-3 text-sm">
                      <div className="text-[11px] uppercase tracking-wide text-muted-foreground">Effective schema</div>
                      <div className="mt-1 font-mono text-foreground">{effectiveMaterializationSchema}</div>
                    </div>
                  </div>
                </div>
                <div className="overflow-hidden rounded-xl border border-border bg-card">
                  <table className="w-full text-sm">
                    <thead>
                      <tr className="bg-muted/60 text-left text-xs font-medium uppercase tracking-wide text-muted-foreground">
                        <th className="px-4 py-3">Table</th>
                        <th className="px-4 py-3">Columns</th>
                        <th className="px-4 py-3">Relationships</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-border">
                      {(selectedModel?.model_definition?.tables || []).map((table) => (
                        <tr key={table.full_name}>
                          <td className="px-4 py-3 font-medium text-foreground">{table.full_name}
                            <label className="ml-3 font-normal">
                              <input type="checkbox" checked={!excludedModelTables.includes(table.full_name)}
                                aria-label={`Generate APIs for ${table.full_name}`}
                                onChange={event => setExcludedModelTables(previous => event.target.checked
                                  ? previous.filter(name => name !== table.full_name) : [...previous, table.full_name])} />
                              Generate APIs
                            </label>
                          </td>
                          <td className="px-4 py-3 text-muted-foreground">{table.columns.length}</td>
                          <td className="px-4 py-3 text-muted-foreground">{table.foreign_keys.length}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            ) : (
              <>
                <div className="mb-5 space-y-1">
                  <h2 className="text-lg font-medium">Select tables</h2>
                  <p className="text-sm text-muted-foreground">
                    Pick the tables you want APIs generated for. Choose their services on the next screen.
                  </p>
                </div>
                <ServerResources
                  serverName={serverName}
                  supportedServer={supportedServer}
                  serverConnectionDetails={serverConnectionDetails}
                  serverResources={selectedResources}
                  unavailableTables={unavailableTables}
                  customerServerId={serverId}
                  updateServerResources={setSelectedResources}
                  resourceType="source"
                  active={step === resourceStep}
                />
              </>
            )}
          </div>
        )}

        {step === servicesStep && (
          <ServicesStep tables={serviceTables} config={foundryFunctionConfig}
            onDefaultsChange={setGlobalFunctions}
            onReset={key => setTableFunctionOverrides(previous => {
              const next = { ...previous }; delete next[key]; return next;
            })}
            onApplyAll={() => setTableFunctionOverrides({})}
            renderDetails={key => usingModelSource
              ? <ModelTableFunctions table={selectedModelTables.find(table => table.full_name === key)!} config={foundryFunctionConfig} />
              : <ResourceFunctionDetail resource={selectedResources.find(resource => foundryResourceKey(resource) === key)!}
                  server={supportedServer && serverName ? buildServer(supportedServer, serverName, serverConnectionDetails) : null}
                  customerServerId={serverId} functionConfig={foundryFunctionConfig} />} />
        )}
        {visitedSteps.has(reviewStep) && (
          <div hidden={step !== reviewStep} className="max-w-3xl space-y-4">
            <ProcedureSummary tables={serviceTables} />
            <div className="rounded-xl border border-border bg-card p-6">
              <h2 className="text-lg font-medium">Review your project</h2>
              <p className="mt-1 text-sm text-muted-foreground">
                Confirm the details below, then generate the project when everything looks right.
              </p>
              <dl className="mt-4 grid grid-cols-1 gap-4 text-sm md:grid-cols-2">
                <div>
                  <dt className="text-muted-foreground">API surface</dt>
                  <dd className="font-medium text-foreground">{surfaceName}</dd>
                </div>
                <div>
                  <dt className="text-muted-foreground">Description</dt>
                  <dd className="font-medium text-foreground">
                    {surfaceDescription || 'None'}
                  </dd>
                </div>
                <div>
                  <dt className="text-muted-foreground">
                    {usingModelSource ? 'Model' : 'Connection'}
                  </dt>
                  <dd className="font-medium text-foreground">
                    {usingModelSource ? selectedModel?.name : serverName}
                  </dd>
                </div>
                <div>
                  <dt className="text-muted-foreground">Source mode</dt>
                  <dd className="font-medium text-foreground">
                    {usingModelSource
                        ? 'Detached data model'
                        : usingExistingServer
                          ? 'Existing connection'
                          : 'New connection'}
                  </dd>
                </div>
                {usingModelSource && (
                  <>
                    <div>
                      <dt className="text-muted-foreground">Target connection</dt>
                      <dd className="font-medium text-foreground">{serverName || 'Not selected'}</dd>
                    </div>
                    <div>
                      <dt className="text-muted-foreground">Materialization schema</dt>
                      <dd className="font-medium text-foreground">
                        {effectiveMaterializationSchema}
                      </dd>
                    </div>
                  </>
                )}
                <div>
                  <dt className="text-muted-foreground">Tables</dt>
                  <dd className="font-medium text-foreground">
                    {usingModelSource
                      ? selectedModelTables.length
                      : selectedResources.length}
                  </dd>
                </div>
                <div>
                  <dt className="text-muted-foreground">Relationships</dt>
                  <dd className="font-medium text-foreground">
                    {usingModelSource
                      ? selectedModel?.relationship_count || 0
                      : 'Driven by live database metadata'}
                  </dd>
                </div>
              </dl>
            </div>

            <div className="rounded-xl border border-border bg-card p-6">
              <h3 className="text-sm font-semibold text-foreground">
                {usingModelSource ? 'Model tables' : 'Selected tables'}
              </h3>
              <div className="mt-3 space-y-2">
                {usingModelSource
                  ? selectedModelTables.map((table) => (
                      <div
                        key={table.full_name}
                        className="flex items-start justify-between gap-3 rounded-lg border border-border px-3 py-2"
                      >
                        <span className="inline-flex items-center gap-1 rounded bg-muted px-2 py-1 text-xs font-medium text-foreground">
                          <Table className="h-3 w-3" />
                          {table.full_name}
                        </span>
                        <div className="flex flex-wrap justify-end gap-1">
                          <span className="rounded bg-[#FF9935]/10 px-2 py-0.5 text-[10px] text-[#cc7a28]">
                            {table.columns.length} columns
                          </span>
                          <span className="rounded bg-[#FF9935]/10 px-2 py-0.5 text-[10px] text-[#cc7a28]">
                            {servicePlanLabels(modelFunctions(table, getEffectiveFunctions(table.full_name, globalFunctions, tableFunctionOverrides)), table.foreign_keys).join(' · ')}
                          </span>
                        </div>
                      </div>
                    ))
                  : selectedResources.map((resource) => {
                      const effectiveFns = plannedFoundryFunctions(
                        resource,
                        getEffectiveFunctions(
                          foundryResourceKey(resource),
                          globalFunctions,
                          tableFunctionOverrides
                        )
                      );
                      const isOverridden = !!tableFunctionOverrides[foundryResourceKey(resource)];
                      return (
                        <div
                          key={resource.resourceID}
                          className={`flex items-start justify-between gap-3 rounded-lg px-3 py-2 ${
                            isOverridden
                              ? 'border border-[#FF9935]/25 bg-[#FF9935]/5'
                              : 'border border-border'
                          }`}
                        >
                          <span
                            className={`inline-flex items-center gap-1 rounded px-2 py-1 text-xs font-medium ${
                              isOverridden
                                ? 'bg-[#FF9935] text-white'
                                : 'bg-muted text-foreground'
                            }`}
                          >
                            <Table className="h-3 w-3" />
                            {(resource.resourceProperties?.schema
                              ? `${resource.resourceProperties.schema}.`
                              : '') + resource.resourceName}
                          </span>
                          <div className="flex flex-wrap justify-end gap-1">
                            {servicePlanLabels(effectiveFns, resourceRelationships(resource.resourceProperties.relationships)).map((fn) => (
                              <span
                                key={`${resource.resourceName}-${fn}`}
                                className="rounded bg-[#FF9935]/10 px-2 py-0.5 text-[10px] text-[#cc7a28]"
                              >
                                {fn}
                              </span>
                            ))}
                          </div>
                        </div>
                      );
                    })}
              </div>
            </div>

            <div className="rounded-xl border border-[#FF9935]/20 bg-[#FF9935]/5 p-6">
              <h3 className="text-sm font-semibold text-[#FF9935]">What will be generated</h3>
              <div className="mt-3 space-y-2 text-sm text-foreground">
                <div className="flex items-center gap-2">
                  <ArrowRight className="h-4 w-4 text-[#FF9935]" />
                  <span>
                    {usingModelSource
                      ? `APIs from ${selectedModel?.table_count || 0} detached model table(s), materialized into the target PostgreSQL connection${serverName ? ` (${serverName})` : ''} under schema ${effectiveMaterializationSchema}.`
                      : `CRUD-style endpoints for ${selectedResources.length} selected table(s), using the function set shown above.`}
                  </span>
                </div>
                <div className="flex items-center gap-2">
                  <ArrowRight className="h-4 w-4 text-[#FF9935]" />
                  <span>Postman collection for testing and team handoff.</span>
                </div>
                <div className="flex items-center gap-2">
                  <ArrowRight className="h-4 w-4 text-[#FF9935]" />
                  <span>Runtime service registry entries so the generated APIs become callable immediately.</span>
                </div>
              </div>
            </div>

            {isGenerating && (
              <div ref={generationProgressRef} role="status" aria-live="polite" className="rounded-xl border border-[#FF9935]/30 bg-[#FF9935]/5 px-4 py-4 shadow-sm">
                <CircularProgressGauge
                  title="Generating"
                  message={generationPhase || 'Generating API Builder project...'}
                />
                <p className="pb-4 text-center text-xs text-muted-foreground">
                  {usingModelSource
                    ? 'Saving the project, materializing the detached model, and generating APIs from its schema.'
                    : 'Saving the project, generating database functions, scanning routes, and building the Postman collection.'}
                </p>
              </div>
            )}

            {generationError && (
              <div
                role="alert"
                className="rounded-xl border border-red-200 bg-red-50 px-4 py-4 text-left shadow-sm"
              >
                <div className="flex items-start gap-3">
                  <div className="mt-0.5 rounded-full bg-red-100 p-2 text-red-700">
                    <AlertTriangle className="h-4 w-4" />
                  </div>
                  <div className="min-w-0">
                    <p className="text-sm font-semibold text-red-900">
                      {foundryErrorTitle(generationError)}
                    </p>
                    <p className="mt-1 whitespace-pre-wrap break-words text-sm text-red-800">
                      {generationError}
                    </p>
                    <p className="mt-2 text-xs text-red-700">
                      {foundryErrorGuidance(generationError)}
                    </p>
                  </div>
                </div>
              </div>
            )}
          </div>
        )}
      </div>

      <div className="sticky bottom-0 flex justify-between border-t border-border bg-white/95 px-8 py-4 backdrop-blur">
        <button
          onClick={step === 0 ? onCancel : previous}
          disabled={isGenerating}
          className="rounded-md bg-muted px-4 py-2 text-sm font-medium text-foreground transition-colors hover:bg-accent"
        >
          {step === 0 ? 'Cancel' : 'Previous'}
        </button>
        <button
          onClick={step === reviewStep ? handleGenerate : next}
          disabled={isGenerating}
          className="rounded-md bg-[#FF9935] px-4 py-2 text-sm font-medium text-white transition-colors hover:bg-[#e8882e] disabled:cursor-not-allowed disabled:opacity-60"
        >
          {step === reviewStep ? (isGenerating ? 'Generating...' : 'Generate') : 'Next'}
        </button>
      </div>
    </div>
  );
}

function FoundryProjectDetail({
  projectId,
  surfaceId,
  onBack,
  onConfigure,
  onOpenEndpoint,
  selectedEndpointId,
}: {
  projectId: string;
  surfaceId?: string | undefined;
  onBack: () => void;
  onConfigure: () => void;
  onOpenEndpoint: (endpointId: string) => void;
  selectedEndpointId?: string | undefined;
}) {
  const { mutate } = useSWRConfig();
  const { data: project, error: projectError, isLoading: projectLoading } =
    useFoundryProject(projectId, surfaceId);
  const hasErrorDetail =
    typeof project?.status_detail === 'string' &&
    /^error\b/i.test(project.status_detail.trim());
  const isError = project?.status === 'error' || hasErrorDetail;
  const { data: endpoints = [] } = useFoundryProjectEndpoints(
    projectId,
    !isError && (project?.status === 'generating' || project?.status === 'created'),
    surfaceId
  );
  const { data: postmanCollection } = useFoundryPostmanCollection(
    projectId,
    !isError && (project?.status === 'generating' || project?.status === 'created'),
    surfaceId
  );
  const hasGeneratedArtifacts =
    endpoints.length > 0 || Boolean(postmanCollection?.item?.length);
  const isGenerating =
    !isError &&
    !hasGeneratedArtifacts &&
    (project?.status === 'generating' || project?.status === 'created');
  const [isDeleting, setIsDeleting] = useState(false);
  const [isRetrying, setIsRetrying] = useState(false);
  const [isEditingSurface, setIsEditingSurface] = useState(false);
  const projectRoutePrefix = useMemo(
    () =>
      project
        ? buildFoundryProjectRoutePrefix(project.id, project.name)
        : '',
    [project?.id, project?.name]
  );
  const normalizedPostmanCollection = useMemo(
    () =>
      postmanCollection && projectRoutePrefix
        ? normalizeFoundryPostmanCollection(postmanCollection, projectRoutePrefix)
        : postmanCollection,
    [postmanCollection, projectRoutePrefix]
  );

  useEffect(() => {
    if (!projectId || !hasGeneratedArtifacts) {
      return;
    }

    void Promise.all([
      mutate((key) => Array.isArray(key) && key[0] === API_BUILDER_SERVICES.getProject),
      mutate((key) => Array.isArray(key) && key[0] === API_BUILDER_SERVICES.listProjects),
    ]);
  }, [hasGeneratedArtifacts, projectId, mutate]);

  useEffect(() => {
    if (!projectLoading && !projectError && project && isUnconfiguredFoundryProject(project.status)) {
      onConfigure();
    }
  }, [projectLoading, projectError, project, onConfigure]);

  if (projectLoading) {
    return (
      <div className="flex h-full items-center justify-center">
        <Loader2 className="h-8 w-8 animate-spin text-muted-foreground" />
      </div>
    );
  }

  if (projectError || !project) {
    return (
      <div className="p-8">
        <p className="font-medium text-foreground">Project could not be loaded.</p>
        <p className="mt-2 text-sm text-muted-foreground">
          {projectError?.message || 'Project not found.'}
        </p>
      </div>
    );
  }

  if (isUnconfiguredFoundryProject(project.status)) {
    return null;
  }

  const projectBaseUrl = getRuntimeConfig('VITE_BACKEND_SERVICES_URI').replace(/\/+$/, '');

  const handleDelete = async () => {
    if (!surfaceId || !window.confirm(`Delete API surface "${project.surface_name || project.name}"?`)) {
      return;
    }

    setIsDeleting(true);
    try {
      await deleteFoundrySurface(project.id, surfaceId, mutate);
      mutate((key) => Array.isArray(key) && key[0] === API_BUILDER_SERVICES.listProjects);
      toast.success('API surface deleted.');
      onBack();
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Failed to delete API surface.');
    } finally {
      setIsDeleting(false);
    }
  };

  const handleRetryGeneration = async () => {
    if (!project) {
      return;
    }

    setIsRetrying(true);
    try {
      await generateFoundryApi(project.id, surfaceId);
      await Promise.all([
        mutate((key) => Array.isArray(key) && key[0] === API_BUILDER_SERVICES.getProject),
        mutate((key) => Array.isArray(key) && key[0] === API_BUILDER_SERVICES.getProjectEndpoints),
        mutate((key) => Array.isArray(key) && key[0] === API_BUILDER_SERVICES.getPostmanCollection),
        mutate((key) => Array.isArray(key) && key[0] === API_BUILDER_SERVICES.listProjects),
      ]);
      toast.success(`Retrying API generation for "${project.name}"...`);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Failed to retry generation.');
    } finally {
      setIsRetrying(false);
    }
  };

  const generationSteps = [
    {
      label: 'Project queued',
      done: project.status === 'generating' || project.status === 'ready',
      detail: 'API Builder accepted the generation request.',
    },
    {
      label: 'Procedures and routes',
      done: endpoints.length > 0,
      detail: endpoints.length > 0
        ? `${endpoints.length} generated endpoints discovered so far.`
        : 'Stored procedures and REST routes are still being assembled.',
    },
    {
      label: 'Postman collection',
      done: Boolean(postmanCollection?.item?.length),
      detail: postmanCollection?.item?.length
        ? `${postmanCollection?.item?.length} requests ready to test.`
        : 'The collection will appear automatically once generation finishes.',
    },
  ];

  return (
    <div className="flex h-full flex-col">
      <div className="border-b border-border bg-card px-8 pb-4 pt-6">
        <button
          onClick={onBack}
          className="mb-3 flex items-center gap-1 text-sm text-muted-foreground transition-colors hover:text-foreground"
        >
          <ArrowLeft className="h-4 w-4" />
          Back to API surfaces
        </button>

        <div className="flex items-start justify-between gap-4">
          <div>
            <h1 className="text-xl font-semibold">{project.surface_name || project.name}</h1>
            <div className="mt-1 flex items-center gap-4 text-sm text-muted-foreground">
              <span className="flex items-center gap-1">
                <Database className="h-3.5 w-3.5" />
                {project.source_kind === 'model'
                  ? `Model - ${project.model_name || 'saved model'}`
                  : `${project.server_type} - ${project.server_name}`}
              </span>
              <span className="flex items-center gap-1">
                <Table className="h-3.5 w-3.5" />
                {project.source_kind === 'model'
                  ? `${project.schema_name || 'materialized schema'} · ${endpoints.length} query endpoints`
                  : `${project.selected_tables.length} tables · ${endpoints.length} endpoints`}
              </span>
            </div>
          </div>

        </div>
      </div>
      <FoundryToolbarBindings onNew={() => onConfigure()}
        onEdit={surfaceId && !isGenerating ? () => setIsEditingSurface(true) : undefined}
        onDelete={surfaceId && !isDeleting ? handleDelete : undefined}
        onDownload={normalizedPostmanCollection && !isGenerating ? () => downloadFoundryPostman(normalizedPostmanCollection, project.surface_name || project.name) : undefined} />
      {isEditingSurface && surfaceId && <FoundryRenameDialog
        target={{ projectId: project.id, surfaceId, name: project.surface_name || project.name, description: project.description ?? '' }}
        onClose={() => setIsEditingSurface(false)}
        onSaved={() => { void mutate(key => Array.isArray(key) && (key[0] === API_BUILDER_SERVICES.getProject || key[0] === API_BUILDER_SERVICES.listProjects)); }} />}

      <div className="flex-1 overflow-y-auto px-8 py-6">
        {isError && (
          <div className="mx-auto max-w-3xl rounded-2xl border border-red-200 bg-gradient-to-br from-red-50 to-white px-6 py-6 shadow-sm">
            <div className="flex items-start justify-between gap-4">
              <div className="flex items-start gap-4">
                <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-red-100">
                  <RefreshCw className="h-5 w-5 text-red-600" />
                </div>
                <div className="min-w-0 flex-1">
                  <p className="text-base font-semibold text-gray-900">
                    {foundryErrorTitle(project.status_detail)}
                  </p>
                  <p className="mt-1 text-sm text-gray-700">
                    {project.status_detail || 'API Builder stopped before the endpoints and Postman collection were fully generated.'}
                  </p>
                  <p className="mt-2 text-xs text-red-700">
                    {foundryErrorGuidance(project.status_detail)}
                  </p>
                </div>
              </div>
              <button
                onClick={handleRetryGeneration}
                disabled={isRetrying}
                className="shrink-0 rounded-md bg-[#FF9935] px-4 py-2 text-sm font-medium text-white transition-colors hover:bg-[#e8882e] disabled:cursor-not-allowed disabled:opacity-60"
              >
                {isRetrying ? 'Retrying...' : 'Retry generation'}
              </button>
            </div>
          </div>
        )}

        {isGenerating && (
          <div className="mx-auto max-w-3xl rounded-2xl border border-amber-200 bg-gradient-to-br from-amber-50 to-white px-6 py-6 shadow-sm">
            <div className="flex items-start gap-4">
              <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-[#FF9935]/10">
                <Loader2 className="h-6 w-6 animate-spin text-[#FF9935]" />
              </div>
              <div className="min-w-0 flex-1">
                <p className="text-base font-semibold text-gray-900">
                  API Builder is still generating this project
                </p>
                <p className="mt-1 text-sm text-gray-600">
                  {project.status_detail ||
                    'Nothing is stuck here. The engine is still building stored procedures, registry entries, and test artifacts for this project.'}
                </p>
                <p className="mt-2 text-xs text-amber-700">
                  This page polls every 3 seconds. You can stay here while it finishes.
                </p>
              </div>
            </div>

            <div className="mt-5 grid gap-3 md:grid-cols-3">
              {generationSteps.map((step) => (
                <div
                  key={step.label}
                  className={`rounded-xl border px-4 py-3 text-left ${
                    step.done
                      ? 'border-emerald-200 bg-emerald-50/70'
                      : 'border-amber-200 bg-white'
                  }`}
                >
                  <div className="flex items-center gap-2">
                    <div
                      className={`h-2.5 w-2.5 rounded-full ${
                        step.done ? 'bg-emerald-500' : 'bg-amber-400 animate-pulse'
                      }`}
                    />
                    <p className="text-sm font-medium text-gray-900">{step.label}</p>
                  </div>
                  <p className="mt-1.5 text-xs text-gray-600">{step.detail}</p>
                </div>
              ))}
            </div>
          </div>
        )}

        {!isGenerating && (
          normalizedPostmanCollection ? (
            <PostmanViewer
              collection={normalizedPostmanCollection}
              defaultBaseUrl={projectBaseUrl}
              apiKeyLabel="API Key"
              selectedRequest={selectedEndpointId
                ? findFoundryRequest(normalizedPostmanCollection.item, selectedEndpointId, endpoints, projectRoutePrefix) ?? null
                : undefined}
              onSelectRequest={request => {
                const endpoint = findFoundryEndpoint(request, endpoints, projectRoutePrefix);
                if (endpoint) onOpenEndpoint(endpoint.id);
              }}
              renderDefinition={(request, tab) => (
                <FoundryEndpointDefinition
                  projectId={project.id}
                  endpointId={findFoundryEndpoint(request, endpoints, projectRoutePrefix)?.id}
                  tab={tab}
                />
              )}
              renderResults={(request, sent, onResponse) => (
                <FoundryRequestResults projectId={project.id}
                  endpointId={findFoundryEndpoint(request, endpoints, projectRoutePrefix)?.id}
                  sent={sent} onResponse={onResponse} />
              )}
            />
          ) : (
            <div className="rounded-lg border border-border bg-card p-6">
              <p className="text-sm text-muted-foreground">
                Postman collection is not ready yet.
              </p>
            </div>
          )
        )}

      </div>
    </div>
  );
}

export default function Foundry() {
  const [searchParams, setSearchParams] = useSearchParams();
  const activeProjectId = useActiveProjectId();
  const view = (searchParams.get('view') as FoundryView | null) || 'projects';
  const platformProjectId = searchParams.get('project_id') || '';
  const routeProjectId = searchParams.get('projectId') || '';
  const projectId =
    canonicalFoundryProjectId(platformProjectId, routeProjectId) || activeProjectId || '';
  const projectListScope = isUuidLike(projectId) ? projectId : undefined;
  const { data: projects = [], isLoading: isProjectsLoading } =
    useFoundryProjects(projectListScope);
  const endpointId = searchParams.get('endpointId') || '';
  const requestedSurfaceId = searchParams.get('surface_id') || undefined;
  const resolvedProject = useMemo(() => {
    if (!projectId) {
      return null;
    }

    return (
      projects.find((project) => project.id === projectId)
      || projects.find((project) => project.name === projectId)
      || projects.find(
        (project) => slugifyFoundryValue(project.name) === slugifyFoundryValue(projectId)
      )
      || null
    );
  }, [projectId, projects]);
  const resolvedProjectId = resolvedProject?.id || projectId;
  const needsEndpointSurface = view === 'endpoint' && !!endpointId && !requestedSurfaceId;
  const { data: linkedEndpoint, isLoading: isLinkedEndpointLoading } = useFoundryProjectEndpoint(
    needsEndpointSurface ? resolvedProjectId : undefined,
    needsEndpointSurface ? endpointId : undefined
  );
  const surfaceId = needsEndpointSurface
    ? linkedEndpoint?.surface_id
    : requestedSurfaceId || (resolvedProject?.surfaces.length === 1 ? resolvedProject.surfaces[0]?.surface_id : undefined);
  const normalizedRouteProjectId = isUuidLike(projectId)
    ? projectId
    : resolvedProject?.id;

  const setProjectsView = useCallback(
    () => setSearchParams(buildFoundrySearch('projects', projectId)),
    [projectId, setSearchParams]
  );
  const setNewView = useCallback(
    (id?: string) => setSearchParams(buildFoundrySearch('new', id || projectId), { replace: true }),
    [projectId, setSearchParams]
  );
  const setDetailView = useCallback(
    (id: string, surfaceId?: string) => {
      rememberActiveProject(id);
      setSearchParams(buildFoundrySearch('detail', id, null, surfaceId));
    },
    [setSearchParams]
  );
  const setGeneratedDetailView = useCallback(
    (id: string, surfaceId?: string) => {
      rememberActiveProject(id);
      setSearchParams(buildFoundrySearch('detail', id, null, surfaceId), { replace: true });
    },
    [setSearchParams]
  );
  const setEndpointView = useCallback(
    (id: string) => {
      rememberActiveProject(resolvedProjectId);
      setSearchParams(buildFoundrySearch('endpoint', resolvedProjectId, id, surfaceId));
    },
    [resolvedProjectId, surfaceId, setSearchParams]
  );

  useEffect(() => {
    if (view === 'detail' && !isProjectsLoading && resolvedProject?.surfaces.length === 0) {
      setNewView(resolvedProject.id);
    }
  }, [view, isProjectsLoading, resolvedProject, setNewView]);

  useEffect(() => {
    if (
      (view === 'detail' || view === 'endpoint')
      && normalizedRouteProjectId
      && (normalizedRouteProjectId !== platformProjectId
        || normalizedRouteProjectId !== routeProjectId)
    ) {
      const nextParams = buildFoundrySearch(
        view,
        normalizedRouteProjectId,
        endpointId,
        surfaceId
      );
      rememberActiveProject(normalizedRouteProjectId);
      setSearchParams(nextParams, {
        replace: true,
      });
    }
  }, [
    endpointId,
    surfaceId,
    normalizedRouteProjectId,
    platformProjectId,
    routeProjectId,
    setSearchParams,
    view,
  ]);

  const content = useMemo(() => {
    if (view === 'new') {
      return (
        <FoundryNewProject
          {...(projectId ? { platformProjectId: projectId } : {})}
          onCancel={setProjectsView}
          onOpenProject={setGeneratedDetailView}
        />
      );
    }

    if ((view === 'detail' || view === 'endpoint') && projectId) {
      if (view === 'detail' && !surfaceId && resolvedProject && resolvedProject.surfaces.length > 1) {
        return <FoundryProjects projects={[resolvedProject]} isLoading={false} onCreate={setNewView} onOpenProject={setDetailView} />;
      }
      if (needsEndpointSurface && isLinkedEndpointLoading) {
        return <div className="flex h-full items-center justify-center"><Loader2 className="h-8 w-8 animate-spin" /></div>;
      }
      if (!isUuidLike(projectId) && isProjectsLoading && !resolvedProject) {
        return (
          <div className="flex h-full items-center justify-center">
            <Loader2 className="h-8 w-8 animate-spin text-muted-foreground" />
          </div>
        );
      }

      return (
        <FoundryProjectDetail
          key={`${resolvedProjectId}:${surfaceId ?? ""}`}
          projectId={resolvedProjectId}
          surfaceId={surfaceId}
          selectedEndpointId={view === 'endpoint' ? endpointId : undefined}
          onBack={setProjectsView}
          onConfigure={setNewView}
          onOpenEndpoint={setEndpointView}
        />
      );
    }

    return (
      <FoundryProjects
        projects={projects}
        isLoading={isProjectsLoading}
        onCreate={setNewView}
        onOpenProject={setDetailView}
      />
    );
  }, [
    endpointId,
    surfaceId,
    isProjectsLoading,
    isLinkedEndpointLoading,
    needsEndpointSurface,
    projectId,
    projects,
    resolvedProject,
    resolvedProjectId,
    setDetailView,
    setEndpointView,
    setGeneratedDetailView,
    setNewView,
    setProjectsView,
    view,
  ]);

  return <div className="h-full bg-white">{content}</div>;
}
