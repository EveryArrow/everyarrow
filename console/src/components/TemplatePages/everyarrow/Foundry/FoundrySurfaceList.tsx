import { useMemo } from 'react';
import type { FoundryProjectOverview, FoundrySurfaceSummary } from '../../../../hooks/useFoundryConsole';
import { buildFoundrySearch } from '../../../../projects/foundryProjectScope';
import { EADataWindow } from '../../../EADataWindow';
import type { EveryArrowGridColumn } from '../../../EveryArrowGrid';

interface SurfaceRow extends FoundrySurfaceSummary {
  workspaceUrl: string;
}

const surfaceRowId = (row: SurfaceRow) => row.surface_id;

export function FoundrySurfaceList({ projects, selectedSurfaceId, onSelectSurface, onOpen }: {
  projects: FoundryProjectOverview[];
  selectedSurfaceId: string | null;
  onSelectSurface: (projectId: string | null, surfaceId: string | null) => void;
  onOpen: (projectId: string, surfaceId: string) => void;
}) {
  const rows = useMemo(() => projects.flatMap(project => project.surfaces.map(surface => ({
    ...surface,
    project_id: project.id,
    workspaceUrl: `${window.location.origin}/foundry?${buildFoundrySearch('detail', project.id, undefined, surface.surface_id)}`,
  }))), [projects]);
  const columns = useMemo<EveryArrowGridColumn<SurfaceRow>[]>(() => [
    { field: 'surface_name', title: 'API Surface', minWidth: 200 },
    { field: 'description', title: 'Description', minWidth: 240 },
    { field: 'workspaceUrl', title: 'Surface URL', minWidth: 280,
      renderCell: row => <a className="text-[#FF9935] underline" href={row.workspaceUrl}
        onClick={event => {
          if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
          event.preventDefault();
          onOpen(row.project_id, row.surface_id);
        }}>{row.workspaceUrl}</a> },
    { field: 'endpoint_count', title: 'Endpoints', type: 'number', width: 120 },
    { field: 'status', title: 'Status', width: 140 },
  ], [onOpen]);

  return <EADataWindow ariaLabel="API surfaces" data={rows} columns={columns}
    getRowId={surfaceRowId} selection="single" selectedRowIds={selectedSurfaceId ? [selectedSurfaceId] : []}
    initialSort={[{ field: 'surface_name', direction: 'asc' }]}
    emptyMessage="No API surfaces configured. Use New in the toolbar."
    onSelectionChange={selected => {
      onSelectSurface(selected[0]?.project_id ?? null, selected[0]?.surface_id ?? null);
    }}
    onRowOpen={row => onOpen(row.project_id, row.surface_id)} />;
}
