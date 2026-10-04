import React, { useState } from 'react';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import useSupportedServers from '../hooks/useSupportedServers';
import Loader from './Loader';
import { getServerIcon } from '../utils';
import { isMatrixSupportedServer } from '../utils/connectorSupport';
import { filterSupportedServersByPredicate } from './serverFilters';

interface SupportedServersProps {
  supportedServer: SupportedServer | null;
  serverConnectionDetails: Record<string, string>;
  updateSupportedServer: (supportedServer: SupportedServer | null) => void;
  updateServerConnectionDetails: (
    connectionDetails:
      | Record<string, string>
      | ((prev: Record<string, string>) => Record<string, string>)
  ) => void;
  supportedServerFilter?: (server: SupportedServer) => boolean;
}

const SupportedServers: React.FC<SupportedServersProps> = ({
  supportedServer,
  updateSupportedServer,
  updateServerConnectionDetails,
  supportedServerFilter,
}) => {
  const { data } = useSupportedServers();
  const [searchTerm, setSearchTerm] = useState('');

  const filteredServers = data
    ? filterSupportedServersByPredicate(data, supportedServerFilter)
        .filter((server: SupportedServer) =>
          server.name.toLowerCase().includes(searchTerm.toLowerCase())
        )
        .sort((a: SupportedServer, b: SupportedServer) => {
          const supportDiff =
            Number(isMatrixSupportedServer(b)) -
            Number(isMatrixSupportedServer(a));
          if (supportDiff !== 0) {
            return supportDiff;
          }
          return a.name.localeCompare(b.name);
        })
    : null;

  const handleServerClick = (supportedServer: SupportedServer) => {
    if (!isMatrixSupportedServer(supportedServer)) {
      return;
    }

    updateSupportedServer(supportedServer);
    const defaultConnectionDetails: Record<string, string> = {};
    supportedServer.properties.forEach((property) => {
      defaultConnectionDetails[property.property_key] = '';
    });

    // Start blank. Do not prefill connector defaults into user creds/forms.
    updateServerConnectionDetails(defaultConnectionDetails);
  };

  if (!data) {
    return <Loader />;
  }

  return (
    <div className="flex flex-col gap-4">
      {/* Search Bar */}
      <input
        type="text"
        placeholder="Search for a supported server..."
        value={searchTerm}
        onChange={(e) => setSearchTerm(e.target.value)}
        className="bg-white px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:border-blue-500"
      />

      {Array.isArray(filteredServers) && filteredServers.length === 0 && (
        <div className="rounded border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          No supported servers rendered for current search term.
        </div>
      )}

      {/* Data servers List */}
      <div className="grid grid-cols-2 sm:grid-cols-3 gap-6">
        {filteredServers?.map((server: SupportedServer, index: number) => {
          const IconComponent = getServerIcon(server.icon);
          const isSupported = isMatrixSupportedServer(server);

          return (
            <div
              key={index}
              className={`flex items-center gap-4 p-4 border rounded-lg transition-all duration-200 ${
                isSupported ? 'cursor-pointer' : 'cursor-not-allowed opacity-50'
              } ${
                supportedServer?.name === server.name
                  ? 'border-[#FF9935] bg-[#FFF4E5]'
                  : 'border-gray-200 hover:bg-gray-100'
              }`}
              onClick={() => handleServerClick(server)}
            >
              <IconComponent className="text-blue-600 w-8 h-8" />
              <div className="flex min-w-0 flex-1 items-center justify-between gap-3">
                <span
                  className={`truncate text-gray-800 font-semibold ${
                    supportedServer?.name === server.name
                      ? 'text-[#FF9935]'
                      : ''
                  }`}
                >
                  {server.name}
                </span>
                {!isSupported && (
                  <span className="shrink-0 text-xs font-medium text-slate-400">
                    Unsupported
                  </span>
                )}
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
};

export default SupportedServers;
