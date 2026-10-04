import React, { useMemo } from 'react';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import { SelectBox } from './everyarrow-controls';
import SupportedServers from './SupportedServers';
import useCustomerServers from '../hooks/useCustomerServers';
import CustomerServer from '../models/everyarrow/CustomerServer';
import useSupportedServers from '../hooks/useSupportedServers';
import { useConnectionHealth } from '../hooks/useConnectionHealth';
import {
  canSelectSavedConnection,
  filterCustomerServersBySupportedServer,
} from './serverFilters';

interface SelectServerProps {
  projectId?: string | undefined;
  supportedServer: SupportedServer | null;
  serverConnectionDetails: Record<string, string>;
  serverId: number | null;
  serverName: string | null;
  updateSupportedServer: (supportedServer: SupportedServer | null) => void;
  updateServerConnectionDetails: (
    connectionDetails:
      | Record<string, string>
      | ((prev: Record<string, string>) => Record<string, string>)
  ) => void;
  updateServerId: (id: number | null) => void;
  updateServerName: (serverName: string | null) => void;
  updateUsingExistingServer: (value: boolean) => void;
  updateServerTested: (tested: boolean) => void;
  supportedServerFilter?: (server: SupportedServer) => boolean;
  useAuthorizedSavedConnectionDiscovery?: boolean;
}

const SelectServer: React.FC<SelectServerProps> = ({
  projectId,
  supportedServer,
  serverConnectionDetails,
  serverId,
  serverName,
  updateSupportedServer,
  updateServerConnectionDetails,
  updateServerId,
  updateServerName,
  updateUsingExistingServer,
  updateServerTested,
  supportedServerFilter,
  useAuthorizedSavedConnectionDiscovery = false,
}) => {
  // Fetch your existing servers from SWR
  const { data: customerServers } = useCustomerServers();
  const projectScoped = useAuthorizedSavedConnectionDiscovery;
  const { data: supportedServers } = useSupportedServers();
  const { connectionHealthById, sortCustomerServers } = useConnectionHealth(
    customerServers,
    supportedServers
  );

  const sortedCustomerServers = useMemo(() => {
    if (!customerServers) {
      return [];
    }
    return sortCustomerServers(
      filterCustomerServersBySupportedServer(
        customerServers,
        supportedServers ?? [],
        supportedServerFilter
      )
    );
  }, [
    customerServers,
    sortCustomerServers,
    supportedServerFilter,
    supportedServers,
  ]);

  const renderConnectionItem = (server: CustomerServer) => {
    const health = connectionHealthById[server.id] ?? 'unknown';
    const isFailing = health === 'failing';
    const isSupported = canSelectSavedConnection(
      server,
      useAuthorizedSavedConnectionDiscovery
    );

    return (
      <div
        className={`flex items-center justify-between gap-3 ${
          isFailing || !isSupported ? 'opacity-50' : ''
        }`}
      >
        <span>{server.name}</span>{' '}
        <span
          className={`text-xs font-medium ${
            !isSupported
              ? 'text-slate-400'
              : health === 'working'
                ? 'text-emerald-600'
                : health === 'failing'
                  ? 'text-slate-400'
                  : 'text-amber-600'
          }`}
        >
          {!isSupported
            ? 'Unsupported'
            : health === 'working'
              ? 'Working'
              : health === 'failing'
                ? 'Unavailable'
                : health === 'checking'
                  ? 'Checking'
                  : 'Unknown'}
        </span>
      </div>
    );
  };

  const handleExistingServerChange = (serverId: number | null) => {
    if (projectScoped && !projectId) return;
    if (!serverId) {
      return;
    }

    // Find the selected server in the fetched data
    const selectedCustomerServer = (customerServers ?? []).find(
      (customerServer: CustomerServer) => customerServer.id === serverId
    );

    const supportedServer =
      (supportedServers ?? []).find(
        (supportedServer: SupportedServer) =>
          supportedServer.id === selectedCustomerServer?.supported_server_id
      ) ?? null;

    if (selectedCustomerServer) {
      if (
        supportedServerFilter &&
        (!supportedServer || !supportedServerFilter(supportedServer))
      ) {
        return;
      }
      if (
        !canSelectSavedConnection(
          selectedCustomerServer,
          useAuthorizedSavedConnectionDiscovery
        )
      ) {
        updateUsingExistingServer(false);
        updateServerTested(false);
        return;
      }

      updateServerConnectionDetails(selectedCustomerServer.connection_details);
      updateServerId(serverId);
      updateServerName(selectedCustomerServer.name);
      updateSupportedServer(supportedServer);
      updateUsingExistingServer(true);
      updateServerTested(true);
    }
  };

  const updateSupportedServerWrapper = (
    supportedServer: SupportedServer | null
  ) => {
    if (customerServers) {
      if (
        customerServers.find(
          (customerServer: CustomerServer) => customerServer.name === serverName
        ) != null
      ) {
        updateServerName(null);
      }
    }

    updateServerId(null);
    updateSupportedServer(supportedServer);
    updateUsingExistingServer(false);
    updateServerTested(false);
  };

  return (
    <div className="flex flex-col gap-4 px-10">
      {/* Heading for existing connections */}
      <div className="flex flex-col gap-2 mt-4">
        <h3 className="text-base font-bold text-gray-800 text-center">
          Existing Connections
        </h3>
        {/* Drop-down to select an existing server */}
        <SelectBox
          className="w-full"
          dataSource={sortedCustomerServers}
          disabled={projectScoped && !projectId}
          placeholder="Select an existing server..."
          valueExpr="id"
          displayExpr="name"
          itemRender={renderConnectionItem}
          showClearButton={true}
          value={serverId}
          onValueChanged={(e) =>
            handleExistingServerChange(
              typeof e.value === 'number' ? e.value : null
            )
          }
        />
      </div>

      <div className="my-3 border-t border-gray-300" />

      {/* Heading for new connection */}
      <div className="flex flex-col gap-2">
        <h3 className="text-base font-bold text-gray-800 text-center">
          New Connection
        </h3>
        {/* Your list of supported server options for creating a new connection */}
        <SupportedServers
          supportedServer={supportedServer}
          serverConnectionDetails={serverConnectionDetails}
          updateSupportedServer={updateSupportedServerWrapper}
          updateServerConnectionDetails={updateServerConnectionDetails}
          {...(supportedServerFilter ? { supportedServerFilter } : {})}
        />
      </div>
    </div>
  );
};

export default SelectServer;
