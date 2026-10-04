import { useCallback, useMemo, useRef, useState } from 'react';
import { useCustomEventListener } from 'react-custom-events';
import useCustomerServers from '../../../../hooks/useCustomerServers';
import CustomerServer from '../../../../models/everyarrow/CustomerServer';
import KeyValueTable from '../../../KeyValueTable';
import AddConnectionWizard from './AddConnectionWizard';
import { toast } from 'sonner';
import useSupportedServers from '../../../../hooks/useSupportedServers';
import { SupportedServer } from '../../../../models/everyarrow/SupportedServer';
import { sendEvent } from '../../../../hooks/useBackend';
import { useEditConnectionStore } from './store';
import { createCustomerServer, validateConnectionParams } from '../utils';
import EditConnection from './EditConnection';
import { isMatrixSupportedServer } from '../../../../utils/connectorSupport';
import { useConnectionHealth } from '../../../../hooks/useConnectionHealth';
import {
  CircleHelp,
  FileUp,
  Frown,
  LoaderCircle,
  Pencil,
  Plus,
  RefreshCw,
  Smile,
  Trash2,
} from 'lucide-react';
import {
  WorkspaceToolbar,
  WorkspaceToolbarButton,
} from '../../../WorkspaceToolbar';
import ConnectionManifestDialog from '../Projects/ConnectionManifestDialog';
import { useActiveProjectId } from '../../../../projects/useActiveProjectId';
import {
  type EveryArrowGridColumn,
  type EveryArrowGridHandle,
} from '../../../EveryArrowGrid';
import { EADataWindow } from '../../../EADataWindow';

export default function Connections() {
  const {
    data: customerServers,
    isLoading: isCustomerServersLoading,
    isValidating,
    mutate,
  } = useCustomerServers();
  const { data: supportedServers, isLoading: isSupportedServersLoading } =
    useSupportedServers();
  const { connectionHealthById, sortCustomerServers } = useConnectionHealth(
    customerServers,
    supportedServers
  );

  const updateServerName = useEditConnectionStore.getState().updateServerName;
  const updateSupportedServer =
    useEditConnectionStore.getState().updateSupportedServer;
  const updateServerConnectionDetails =
    useEditConnectionStore.getState().updateServerConnectionDetails;

  const [focusedRowId, setFocusedRowId] = useState<number>(-1);
  const [addWizardOpen, setAddWizardOpen] = useState<boolean>(false);
  const [editOpen, setEditOpen] = useState<boolean>(false);
  const [importOpen, setImportOpen] = useState<boolean>(false);
  const projectId = useActiveProjectId();

  const gridRef = useRef<EveryArrowGridHandle | null>(null);
  const supportedServersRef = useRef<SupportedServer[]>([]);
  const connectionHealthRef = useRef(connectionHealthById);

  supportedServersRef.current = supportedServers ?? [];
  connectionHealthRef.current = connectionHealthById;

  const refresh = useCallback(() => {
    void mutate();
  }, [mutate]);

  // Refresh
  useCustomEventListener('onConnectionsGridRefresh', refresh);

  // Add
  useCustomEventListener('onConnectionsGridAdd', () => setAddWizardOpen(true));

  const openConnection = useCallback(
    (customerServer: CustomerServer) => {
      const supportedServer =
        supportedServers?.find(
          (supportedServer) =>
            supportedServer.id === customerServer.supported_server_id
        ) ?? null;

      updateServerName(customerServer.name);
      updateSupportedServer(supportedServer);
      updateServerConnectionDetails(customerServer.connection_details);

      setEditOpen(true);
    },
    [
      supportedServers,
      updateServerConnectionDetails,
      updateServerName,
      updateSupportedServer,
    ]
  );

  const editSelectedConnection = useCallback(() => {
    if (!customerServers) return;

    if (focusedRowId === -1) {
      toast.warning('Select a connection from the grid');
      return;
    }

    const customerServer = customerServers.find(
      (candidate) => candidate.id === focusedRowId
    );

    if (!customerServer) {
      toast.error(`Could not find connection with id ${focusedRowId}`);
      return;
    }

    openConnection(customerServer);
  }, [customerServers, focusedRowId, openConnection]);

  // Edit
  useCustomEventListener('onConnectionsGridEdit', editSelectedConnection);

  const columns = useMemo<EveryArrowGridColumn<CustomerServer>[]>(
    () => [
      {
        field: 'name',
        title: 'Name',
        minWidth: 200,
        renderCell: (row) => (
          <span
            className={`font-medium ${!isMatrixSupportedServer(row) ? 'text-slate-400' : ''}`}
          >
            {row.name}
          </span>
        ),
      },
      {
        field: 'id',
        title: 'Status',
        width: 72,
        minWidth: 72,
        sortable: false,
        filterable: false,
        align: 'center',
        renderCell: (row) => {
          const supported = isMatrixSupportedServer(row);
          const health = connectionHealthRef.current[row.id] ?? 'unknown';
          const label = !supported
            ? 'Unsupported'
            : health === 'working'
              ? 'Working'
              : health === 'failing'
                ? 'Unavailable'
                : health === 'checking'
                  ? 'Checking'
                  : 'Unknown';
          const iconClass = 'h-5 w-5';

          return (
            <span
              className="inline-flex items-center justify-center"
              title={label}
            >
              {!supported ? (
                <CircleHelp className={`${iconClass} text-slate-400`} />
              ) : health === 'working' ? (
                <Smile className={`${iconClass} text-emerald-600`} />
              ) : health === 'failing' ? (
                <Frown className={`${iconClass} text-rose-600`} />
              ) : health === 'checking' ? (
                <LoaderCircle
                  className={`${iconClass} animate-spin text-sky-600`}
                />
              ) : (
                <CircleHelp className={`${iconClass} text-slate-400`} />
              )}
              <span className="sr-only">{label}</span>
            </span>
          );
        },
      },
      {
        field: 'type',
        title: 'Type',
      },
      {
        field: 'server_type',
        title: 'Server Type',
        renderCell: (row) => (
          <span
            className={!isMatrixSupportedServer(row) ? 'text-slate-400' : ''}
          >
            {row.server_type}
          </span>
        ),
      },
      {
        field: 'connection_details',
        title: 'Connection Details',
        minWidth: 280,
        sortable: false,
        filterable: false,
        renderCell: function ConnectionDetailsCell(row) {
          if (!Object.entries(row.connection_details ?? {}).length) return null;

          const supportedServer = supportedServersRef.current.find(
            (server) => server.id === row.supported_server_id
          );
          return (
            <KeyValueTable
              data={row.connection_details ?? {}}
              supportedServerProperties={supportedServer?.properties ?? []}
            />
          );
        },
      },
      {
        field: 'created_at',
        title: 'Created',
        type: 'datetime',
      },
      {
        field: 'updated_at',
        title: 'Updated',
        type: 'datetime',
      },
    ],
    []
  );

  const deleteSelectedConnection = useCallback(() => {
    if (focusedRowId === -1) {
      toast.warning('Select a connection from the grid');
      return;
    }

    void sendEvent(new AbortController(), {
      type: 'delete_customer_server',
      params: { id: focusedRowId },
    })
      .then(async () => {
        gridRef.current?.clearSelection();
        setFocusedRowId(-1);
        await mutate();
      })
      .catch((deleteError: Error) => toast.error(deleteError.message));
  }, [focusedRowId, mutate]);

  useCustomEventListener('onConnectionsGridDelete', deleteSelectedConnection);

  const isGridReady =
    !isCustomerServersLoading &&
    !isSupportedServersLoading &&
    customerServers !== undefined &&
    supportedServers !== undefined;

  const handleAddSubmit = async (
    supportedServer: SupportedServer | null,
    serverName: string | null,
    serverConnectionDetails: Record<string, string>
  ): Promise<boolean> => {
    if (
      !validateConnectionParams(
        serverName,
        supportedServer,
        serverConnectionDetails
      ) ||
      !supportedServer ||
      !serverName
    ) {
      return false;
    }

    const response = await createCustomerServer(
      supportedServer,
      serverName,
      serverConnectionDetails
    );

    const success = response != null;

    if (success) {
      refresh();
      setAddWizardOpen(false);
    }

    return success;
  };

  const handleEditSubmit = async (
    supportedServer: SupportedServer | null,
    serverName: string | null,
    serverConnectionDetails: Record<string, string>
  ): Promise<boolean> => {
    if (
      !validateConnectionParams(
        serverName,
        supportedServer,
        serverConnectionDetails
      ) ||
      !customerServers
    ) {
      return false;
    }

    return sendEvent(null, {
      type: 'update_customer_server',
      params: {
        id: focusedRowId,
        name: serverName,
        connection_properties: serverConnectionDetails,
        supported_server_id: supportedServer?.id,
      },
    })
      .then(() => {
        toast.success('Connection Updated');
        refresh();
        setEditOpen(false);
        return true;
      })
      .catch((error) => {
        toast.error(
          'Unable to update connection. Error: ' + (error as Error).message,
          {
            duration: 3000,
          }
        );
        return false;
      });
  };

  return (
    <>
      <WorkspaceToolbar
        primary={
          <div className="text-white">
            <div className="text-sm font-semibold">Connections</div>
            <div className="text-xs text-slate-300">
              {isCustomerServersLoading
                ? 'Loading connections...'
                : `${customerServers?.length ?? 0} configured connection${customerServers?.length === 1 ? '' : 's'}`}
            </div>
          </div>
        }
      >
        <WorkspaceToolbarButton onClick={refresh} disabled={isValidating}>
          <RefreshCw
            className={`h-4 w-4 ${isValidating ? 'animate-spin' : ''}`}
          />
          Refresh
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          onClick={editSelectedConnection}
          disabled={focusedRowId === -1}
        >
          <Pencil className="h-4 w-4" />
          Edit
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          tone="danger"
          onClick={deleteSelectedConnection}
          disabled={focusedRowId === -1}
        >
          <Trash2 className="h-4 w-4" />
          Delete
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          onClick={() => setImportOpen(true)}
          disabled={!projectId}
        >
          <FileUp className="h-4 w-4" />
          Import
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          tone="primary"
          onClick={() => setAddWizardOpen(true)}
        >
          <Plus className="h-4 w-4" />
          New Connection
        </WorkspaceToolbarButton>
      </WorkspaceToolbar>
      <div className="min-h-[640px] space-y-6 p-6">
        <div className="min-h-[560px] rounded-lg bg-white shadow-md">
          <div className="flex justify-center w-full">
            {isGridReady ? (
              <EADataWindow
                ref={gridRef}
                ariaLabel="Connections"
                data={sortCustomerServers(customerServers)}
                columns={columns}
                getRowId={(row) => row.id}
                selection="single"
                pagination={{ pageSize: 10, pageSizes: [5, 10, 20] }}
                minimumHeight={360}
                minimumRowHeight={96}
                loading={isValidating}
                onSelectionChange={(rows) => setFocusedRowId(rows[0]?.id ?? -1)}
                onRowOpen={openConnection}
              />
            ) : (
              <div className="flex min-h-[320px] items-center justify-center text-sm text-slate-500">
                Loading connections...
              </div>
            )}
          </div>
        </div>
      </div>
      <AddConnectionWizard
        isOpen={addWizardOpen}
        close={() => setAddWizardOpen(false)}
        handleSubmit={handleAddSubmit}
      />
      <EditConnection
        isOpen={editOpen}
        close={() => setEditOpen(false)}
        handleSubmit={handleEditSubmit}
      />
      {projectId && (
        <ConnectionManifestDialog
          open={importOpen}
          projectId={projectId}
          onOpenChange={setImportOpen}
          onImported={async () => {
            await mutate();
          }}
        />
      )}
    </>
  );
}
