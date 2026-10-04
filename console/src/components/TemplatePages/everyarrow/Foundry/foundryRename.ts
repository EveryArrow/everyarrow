import { renameFoundrySurface } from '../../../../hooks/useFoundryConsole';
import { updateProjectName } from '../../../../projects/projectService';

export interface RenameTarget { projectId: string; surfaceId?: string; name: string; description?: string }
export interface RouteChange { method: string; old_url: string; new_url: string }
export interface RenamePreview { name: string; old_name: string; route_changes: RouteChange[] }

async function request(target: RenameTarget, input: {
  name: string; description?: string; preview?: boolean; confirmed?: boolean; expected_name?: string; expected_route_changes?: RouteChange[];
}): Promise<unknown> {
  const result = target.surfaceId
    ? await renameFoundrySurface({ ...input, project_id: target.projectId, surface_id: target.surfaceId })
    : await updateProjectName(target.projectId, input);
  if (!result || typeof result !== 'object') throw new Error('Rename returned an invalid response.');
  const value = result as Record<string, unknown>;
  if (value.status === 'error' || value.success === false || value.error) {
    throw new Error(typeof value.message === 'string' ? value.message : 'Rename failed.');
  }
  if (value.id !== (target.surfaceId ?? target.projectId)) throw new Error('Rename returned a different project or surface.');
  return result;
}

export async function previewFoundryRename(target: RenameTarget, name: string): Promise<RenamePreview> {
  const value = await request(target, { name: name.trim(), preview: true }) as Record<string, unknown>;
  if (typeof value.name !== 'string' || typeof value.old_name !== 'string' || !Array.isArray(value.route_changes)
    || !value.route_changes.every(change => change && typeof change === 'object'
      && typeof change.method === 'string' && typeof change.old_url === 'string' && typeof change.new_url === 'string')) {
    throw new Error('Rename preview returned an invalid route contract.');
  }
  return { name: value.name, old_name: value.old_name, route_changes: value.route_changes };
}

export async function confirmFoundryRename(target: RenameTarget, preview: RenamePreview, description?: string): Promise<void> {
  await request(target, { name: preview.name, confirmed: true, expected_name: preview.old_name,
    expected_route_changes: preview.route_changes,
    ...(target.surfaceId && description !== undefined ? { description } : {}) });
}
