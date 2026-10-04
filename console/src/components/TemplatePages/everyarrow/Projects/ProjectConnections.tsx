import {
  Copy,
  FileUp,
  Plus,
  RefreshCw,
  TestTube2,
} from 'lucide-react';
import { useState } from 'react';
import {
  WorkspaceToolbar,
  WorkspaceToolbarButton,
} from '../../../WorkspaceToolbar';
import AddConnectionWizard from '../Connections/AddConnectionWizard';
import type { ProjectConnection } from '../../../../projects/projectConnectionTypes';
import {
  CopyConnectionDialog,
} from './ProjectConnectionDialogs';
import { useProjectConnectionWorkspace } from './useProjectConnectionWorkspace';
import ConnectionManifestDialog from './ConnectionManifestDialog';

interface ProjectConnectionsProps {
  projectId: string;
  readOnly?: boolean;
}

export default function ProjectConnections({
  projectId,
  readOnly = false,
}: ProjectConnectionsProps) {
  const workspace = useProjectConnectionWorkspace(projectId);
  const [importOpen, setImportOpen] = useState(false);

  return (
    <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
      <WorkspaceToolbar
        primary={
          <div className="text-white">
            <div className="text-sm font-semibold">Connections used by this project</div>
            <div className="text-xs text-slate-300">
              {workspace.loading
                ? 'Loading...'
                : `${workspace.associations.length} in use`}
            </div>
          </div>
        }
      >
        <WorkspaceToolbarButton
          onClick={() => void workspace.refresh()}
          disabled={workspace.loading}
        >
          <RefreshCw className="h-4 w-4" /> Refresh
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          onClick={() => setImportOpen(true)}
          disabled={readOnly}
        >
          <FileUp className="h-4 w-4" /> Import
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          tone="primary"
          onClick={() => workspace.setAddOpen(true)}
          disabled={readOnly}
        >
          <Plus className="h-4 w-4" /> Add
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          onClick={workspace.openCopy}
          disabled={readOnly || !workspace.selectedAssociation}
        >
          <Copy className="h-4 w-4" /> Copy
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          onClick={() => void workspace.test()}
          disabled={!workspace.selectedAssociation || workspace.testing}
        >
          <TestTube2 className="h-4 w-4" />
          {workspace.testing ? 'Testing...' : 'Test'}
        </WorkspaceToolbarButton>
      </WorkspaceToolbar>

      <ProjectConnectionsTable
        loading={workspace.loading}
        associations={workspace.associations}
        selectedAssociationId={workspace.selectedAssociationId}
        onSelect={workspace.setSelectedAssociationId}
      />

      <AddConnectionWizard
        isOpen={workspace.addOpen}
        close={() => workspace.setAddOpen(false)}
        handleSubmit={workspace.add}
      />
      <ConnectionManifestDialog
        open={importOpen}
        projectId={projectId}
        onOpenChange={setImportOpen}
        onImported={async () => {
          await workspace.refresh();
        }}
      />
      <CopyConnectionDialog
        open={workspace.copyOpen}
        sourceName={
          workspace.selectedAssociation?.connection_name || 'connection'
        }
        name={workspace.copyName}
        fields={workspace.copyFields}
        replacements={workspace.copyReplacements}
        saving={workspace.saving}
        onOpenChange={workspace.setCopyOpen}
        onNameChange={workspace.setCopyName}
        onReplacementChange={(key, value) =>
          workspace.setCopyReplacements((current) => ({
            ...current,
            [key]: value,
          }))
        }
        onCopy={() => void workspace.copy()}
      />

    </div>
  );
}

function ProjectConnectionsTable({
  loading,
  associations,
  selectedAssociationId,
  onSelect,
}: {
  loading: boolean;
  associations: ProjectConnection[];
  selectedAssociationId: string | null;
  onSelect: (associationId: string) => void;
}) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[720px] text-left text-sm">
        <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
          <tr>
            <th className="w-12 px-4 py-3">
              <span className="sr-only">Select</span>
            </th>
            <th className="px-4 py-3">Connection</th>
            <th className="px-4 py-3">Server</th>
            <th className="px-4 py-3">Type</th>
            <th className="px-4 py-3">Updated</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {associations.map((association) => (
            <ProjectConnectionRow
              key={association.id}
              association={association}
              selected={association.id === selectedAssociationId}
              onSelect={() => onSelect(association.id)}
            />
          ))}
        </tbody>
      </table>
      {!loading && associations.length === 0 && (
        <div className="p-10 text-center text-sm text-slate-500">
          No saved connections are used by this project’s surfaces or pipelines yet.
        </div>
      )}
    </div>
  );
}

function ProjectConnectionRow({
  association,
  selected,
  onSelect,
}: {
  association: ProjectConnection;
  selected: boolean;
  onSelect: () => void;
}) {
  return (
    <tr
      className={selected ? 'bg-orange-50' : 'hover:bg-slate-50'}
      onClick={onSelect}
    >
      <td className="px-4 py-4">
        <input
          type="radio"
          name="project-connection"
          aria-label={`Select ${association.connection_name}`}
          checked={selected}
          onChange={onSelect}
        />
      </td>
      <td className="px-4 py-4 font-medium text-slate-900">
        {association.connection_name}
      </td>
      <td className="px-4 py-4 text-slate-600">{association.server_name}</td>
      <td className="px-4 py-4 text-slate-600">{association.server_type}</td>
      <td className="px-4 py-4 text-slate-500">
        {new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' }).format(
          new Date(association.updated_at)
        )}
      </td>
    </tr>
  );
}
