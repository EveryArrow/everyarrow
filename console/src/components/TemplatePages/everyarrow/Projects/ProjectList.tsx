import { useSWRConfig } from 'swr';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useCustomEventListener } from 'react-custom-events';
import { toast } from 'sonner';
import { Button } from '../../../button';
import { Input } from '../../../input';
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '../../../alert-dialog';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '../../../dialog';
import Loader from '../../../Loader';
import {
  archiveProject,
  createProject,
} from '../../../../projects/projectService';
import {
  refreshProjectCaches,
  useProjects,
} from '../../../../projects/useProjects';
import type { PlatformProject } from '../../../../projects/types';
import { projectArchiveConfirmation } from '../../../../projects/projectPolicy';
import {
  buildProjectConsoleRoute,
  PROJECT_SELECTION_QUERY_KEY,
  rememberActiveProject,
} from '../../../../projects/activeProject';
import { useActiveProjectId } from '../../../../projects/useActiveProjectId';
import { ensureCurrentProject } from '../../../../projects/currentProject';
import {
  isProjectScopedConsolePath,
  normalizeConsoleFeaturePath,
} from '../../../../modules/consoleModules';

const PROJECT_DESTINATION_LABELS: Record<string, string> = {
  connections: 'Connections',
  foundry: 'Foundry',
  pipelines: 'DITTOE',
  orchestrations: 'DITTOE',
  'pipelines-maintenance': 'DITTOE',
  analyze: 'Perch',
};

const formatUpdated = (value: string) =>
  new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' }).format(
    new Date(value)
  );

export default function ProjectList() {
  const { mutate } = useSWRConfig();
  const navigate = useNavigate();
  const { secondNav: linkedProjectId } = useParams();
  const [searchParams] = useSearchParams();
  const requestedFeaturePath = searchParams.get(PROJECT_SELECTION_QUERY_KEY);
  const normalizedRequestedFeature =
    normalizeConsoleFeaturePath(requestedFeaturePath);
  const requestedDestination = isProjectScopedConsolePath(requestedFeaturePath)
    ? PROJECT_DESTINATION_LABELS[normalizedRequestedFeature] ||
      requestedFeaturePath
    : null;
  const projects = useProjects(false);
  const [createOpen, setCreateOpen] = useState(false);
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [saving, setSaving] = useState(false);
  const [archiveTarget, setArchiveTarget] = useState<PlatformProject | null>(
    null
  );
  const currentProjectId = useActiveProjectId();
  const archiveButtonRef = useRef<HTMLButtonElement | null>(null);
  const currentProject = useMemo(
    () =>
      (projects.data || []).find(
        (project) => project.id === currentProjectId
      ) || null,
    [currentProjectId, projects.data]
  );

  useCustomEventListener('onProjectsCreate', () => setCreateOpen(true));
  useCustomEventListener('onProjectsArchive', () => {
    if (currentProject && !currentProject.is_default) {
      setArchiveTarget(currentProject);
    }
  });
  useCustomEventListener<{ instance?: HTMLButtonElement | null }>(
    'onProjectsArchive_load',
    ({ instance }) => {
      archiveButtonRef.current = instance || null;
    }
  );
  useEffect(() => {
    if (archiveButtonRef.current) {
      archiveButtonRef.current.disabled =
        !currentProject || currentProject.is_default;
    }
  }, [currentProject]);

  const activeProjects = useMemo(
    () =>
      (projects.data || []).filter((project) => project.status === 'ACTIVE'),
    [projects.data]
  );

  const openProject = (projectId: string) => {
    rememberActiveProject(projectId);
    navigate(
      requestedDestination && requestedFeaturePath
        ? buildProjectConsoleRoute(requestedFeaturePath, projectId)
        : '/projects'
    );
  };

  useEffect(() => {
    if (!linkedProjectId || projects.isLoading || !projects.data) return;
    if (activeProjects.some((project) => project.id === linkedProjectId)) {
      rememberActiveProject(linkedProjectId);
    }
    navigate('/projects', { replace: true });
  }, [
    linkedProjectId,
    projects.isLoading,
    projects.data,
    activeProjects,
    navigate,
  ]);

  const handleCreate = async () => {
    if (!name.trim()) {
      toast.error('Enter a project name.');
      return;
    }
    setSaving(true);
    try {
      const created = await createProject({ name, description });
      await refreshProjectCaches(mutate, created.id);
      setCreateOpen(false);
      setName('');
      setDescription('');
      openProject(created.id);
    } catch (error) {
      toast.error(
        error instanceof Error ? error.message : 'Project creation failed.'
      );
    } finally {
      setSaving(false);
    }
  };

  const handleArchive = async () => {
    if (!archiveTarget) return;
    try {
      await archiveProject(archiveTarget.id);
      await refreshProjectCaches(mutate, archiveTarget.id);
      if (archiveTarget.id === currentProjectId) {
        await ensureCurrentProject();
      }
      toast.success(`${archiveTarget.name} was archived.`);
      setArchiveTarget(null);
    } catch (error) {
      toast.error(
        error instanceof Error ? error.message : 'Project archive failed.'
      );
    }
  };

  if (projects.isLoading) {
    return <Loader />;
  }

  return (
    <main className="min-h-full bg-slate-50 p-4 sm:p-6 lg:p-8">
      <div className="mx-auto max-w-7xl space-y-8">
        <header>
          <div>
            <p className="text-sm font-semibold uppercase tracking-wide text-orange-700">
              EveryArrow Console
            </p>
            <h1 className="mt-1 text-3xl font-semibold text-slate-950">
              Projects
            </h1>
            <p className="mt-2 max-w-2xl text-sm text-slate-600">
              Select your current project, then use the main menu to open its
              tools.
            </p>
          </div>
        </header>

        {requestedDestination && (
          <section
            role="status"
            aria-live="polite"
            className="rounded-xl border border-orange-200 bg-orange-50 px-4 py-3 text-orange-950"
          >
            <h2 className="font-semibold">
              Select a project to open {requestedDestination}
            </h2>
            <p className="mt-1 text-sm text-orange-900">
              Open an existing project or create one first. The selected project
              becomes the context for its connections, DITTOE, Foundry, and
              operational data.
            </p>
          </section>
        )}

        {activeProjects.length > 0 && (
          <section aria-labelledby="projects-heading">
            <h2
              id="projects-heading"
              className="text-lg font-semibold text-slate-900"
            >
              Projects
            </h2>
            <div className="mt-3 grid gap-3 md:grid-cols-2 xl:grid-cols-3">
              {activeProjects.map((project) => (
                <button
                  key={project.id}
                  type="button"
                  onClick={() => openProject(project.id)}
                  className={`rounded-xl border bg-white p-4 text-left shadow-sm transition hover:border-orange-300 hover:shadow focus:outline-none focus-visible:ring-2 focus-visible:ring-orange-500 ${
                    project.id === currentProjectId
                      ? 'border-orange-400 ring-2 ring-orange-100'
                      : 'border-slate-200'
                  }`}
                >
                  <span className="font-semibold text-slate-950">
                    {project.name}
                  </span>
                  {project.id === currentProjectId && (
                    <span className="ml-2 rounded-full bg-orange-100 px-2 py-0.5 text-[10px] font-semibold uppercase text-orange-800">
                      Current
                    </span>
                  )}
                  <span className="mt-2 block line-clamp-2 text-sm text-slate-600">
                    {project.description || 'No description'}
                  </span>
                  <span className="mt-3 block text-xs text-slate-500">
                    Updated {formatUpdated(project.updated_at)}
                  </span>
                </button>
              ))}
            </div>
          </section>
        )}

        {activeProjects.length === 0 && (
          <section className="rounded-xl border border-slate-200 bg-white p-8 text-center shadow-sm">
            <h2 className="font-semibold text-slate-900">No projects yet</h2>
            <p className="mt-1 text-sm text-slate-600">
              Use Create in the toolbar to create the first project.
            </p>
          </section>
        )}
      </div>

      <Dialog open={createOpen} onOpenChange={setCreateOpen}>
        <DialogContent
          className="bg-white sm:max-w-lg create-project-dialog"
          aria-describedby="create-project-description"
        >
          <DialogHeader>
            <DialogTitle>Create project</DialogTitle>
            <DialogDescription>
              Create the product-neutral workspace first. Connections and
              product resources are associated afterward.
            </DialogDescription>
          </DialogHeader>
          <div className="space-y-4 py-2">
            <label className="block text-sm font-medium text-slate-800">
              Project name
              <Input
                className="mt-1"
                value={name}
                maxLength={120}
                disabled={saving}
                onChange={(event) => setName(event.target.value)}
              />
            </label>
            <label className="block text-sm font-medium text-slate-800">
              Description
              <textarea
                id="create-project-description"
                className="create-project-description mt-1 min-h-24 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-orange-500 focus:outline-none focus:ring-2 focus:ring-orange-200"
                value={description}
                maxLength={1000}
                disabled={saving}
                style={{ backgroundColor: '#ffffff', color: '#1e293b' }}
                onChange={(event) => setDescription(event.target.value)}
              />
            </label>
          </div>
          <DialogFooter>
            <Button
              variant="outline"
              disabled={saving}
              onClick={() => setCreateOpen(false)}
            >
              Cancel
            </Button>
            <Button
              disabled={saving || !name.trim()}
              onClick={() => void handleCreate()}
            >
              {saving ? 'Creating…' : 'Create'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <style>{`
        .create-project-dialog .create-project-description {
          background-color: #ffffff !important;
          color: #1e293b !important;
        }
      `}</style>

      <AlertDialog
        open={archiveTarget != null}
        onOpenChange={(open) => !open && setArchiveTarget(null)}
      >
        <AlertDialogContent className="bg-white">
          <AlertDialogHeader>
            <AlertDialogTitle>Archive project</AlertDialogTitle>
            <AlertDialogDescription>
              {archiveTarget ? projectArchiveConfirmation(archiveTarget) : ''}
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>Cancel</AlertDialogCancel>
            <AlertDialogAction onClick={() => void handleArchive()}>
              Archive
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </main>
  );
}
