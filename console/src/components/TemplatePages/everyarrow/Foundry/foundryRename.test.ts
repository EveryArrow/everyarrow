import { beforeEach, expect, it, vi } from 'vitest';
import { renameFoundrySurface } from '../../../../hooks/useFoundryConsole';
import { updateProjectName } from '../../../../projects/projectService';
import { confirmFoundryRename, previewFoundryRename } from './foundryRename';

vi.mock('../../../../hooks/useFoundryConsole', () => ({ renameFoundrySurface: vi.fn() }));
vi.mock('../../../../projects/projectService', () => ({ updateProjectName: vi.fn() }));
beforeEach(() => vi.clearAllMocks());
const preview = { name: 'New', old_name: 'Old', route_changes: [
  { method: 'GET', old_url: '/old/sales/items', new_url: '/new/sales/items' },
] };

it('uses the canonical project update for project names', async () => {
  vi.mocked(updateProjectName).mockResolvedValue({ id: 'p', ...preview });
  await expect(previewFoundryRename({ projectId: 'p', name: 'Old' }, ' New ')).resolves.toEqual(preview);
  expect(updateProjectName).toHaveBeenCalledWith('p', { name: 'New', preview: true });
  expect(renameFoundrySurface).not.toHaveBeenCalled();
});

it('sends the reviewed names and routes when confirming an exact surface', async () => {
  vi.mocked(renameFoundrySurface).mockResolvedValue({ id: 's', ...preview });
  await confirmFoundryRename({ projectId: 'p', surfaceId: 's', name: 'Old' }, preview);
  expect(renameFoundrySurface).toHaveBeenCalledWith({ project_id: 'p', surface_id: 's', name: 'New',
    confirmed: true, expected_name: 'Old', expected_route_changes: preview.route_changes });
});

it('rejects failed, mismatched, and malformed previews', async () => {
  const target = { projectId: 'p', surfaceId: 's', name: 'Old' };
  vi.mocked(renameFoundrySurface).mockResolvedValueOnce({ status: 'error', message: 'Name conflicts.' });
  await expect(previewFoundryRename(target, 'New')).rejects.toThrow('Name conflicts.');
  vi.mocked(renameFoundrySurface).mockResolvedValueOnce({ id: 'another', ...preview });
  await expect(previewFoundryRename(target, 'New')).rejects.toThrow('different project or surface');
  vi.mocked(renameFoundrySurface).mockResolvedValueOnce({ id: 's', ...preview, route_changes: [{}] });
  await expect(previewFoundryRename(target, 'New')).rejects.toThrow('invalid route contract');
});

it('edits a surface description without changing the platform project', async () => {
  vi.mocked(renameFoundrySurface).mockResolvedValue({ id: 's', ...preview });
  await confirmFoundryRename({ projectId: 'p', surfaceId: 's', name: 'Old' }, preview, 'Customer API');
  expect(renameFoundrySurface).toHaveBeenCalledWith(expect.objectContaining({ project_id: 'p', surface_id: 's', description: 'Customer API' }));
  expect(updateProjectName).not.toHaveBeenCalled();
});
