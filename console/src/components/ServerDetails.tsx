import React from 'react';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import { isSecretConnectionField } from '../utils/connectionFields';
import ConnectionTestButton from './ConnectionTestButton';

interface ServerDetailsProps {
  serverName: string | null;
  supportedServer: SupportedServer | null;
  serverConnectionDetails: Record<string, string>;
  updateServerName: (server: string) => void;
  updateServerConnectionDetails: (
    config:
      | Record<string, string>
      | ((prev: Record<string, string>) => Record<string, string>)
  ) => void;
  updateServerTested?: (tested: boolean) => void;
  showTestConnection?: boolean;
}

const ServerDetails: React.FC<ServerDetailsProps> = ({
  serverName,
  supportedServer,
  serverConnectionDetails,
  updateServerName,
  updateServerConnectionDetails,
  updateServerTested,
  showTestConnection = true,
}) => {
  const handleConnectionDetailsChange = (
    e: React.ChangeEvent<HTMLInputElement>
  ) => {
    const { name, value } = e.target;
    if (supportedServer)
      updateServerConnectionDetails((serverConnectionDetails) => ({
        ...serverConnectionDetails,
        ...{ [name]: value },
      }));

    if (updateServerTested) updateServerTested(false);
  };

  return (
    <div className="flex flex-col gap-6 px-10">
      {/* Selected Source Display */}
      <div className="text-center text-xl font-semibold text-gray-700">
        Selected Server:
        <span className="text-[#FF9935]">{supportedServer?.name}</span>
      </div>

      <div className="flex flex-col">
        <label className="mb-2 text-xl font-semibold text-gray-700">Name</label>
        <input
          value={serverName ?? ''}
          onChange={(e) => updateServerName(e.target.value)}
          className="bg-white px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:border-blue-500"
        />
      </div>

      <div className="text-xl font-semibold text-gray-700">Credentials</div>

      {/* Dynamic Input Fields */}
      <div className="grid grid-cols-1 sm:grid-cols-2 gap-6">
        {supportedServer?.properties
          .sort((property) => property.order_id ?? 0)
          .map((prop) => (
            <div key={prop.property_key} className="flex flex-col">
              <label className="mb-2 text-sm font-medium text-gray-600">
                {prop.display_name}
              </label>
              <input
                type={isSecretConnectionField(prop) ? 'password' : 'text'}
                name={prop.property_key}
                value={serverConnectionDetails[prop.property_key] || ''}
                onChange={handleConnectionDetailsChange}
                className="bg-white px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:border-blue-500"
              />
            </div>
          ))}
      </div>

      {showTestConnection && (
        <div className="mt-4 flex flex-col items-center gap-4">
          <ConnectionTestButton
            serverName={serverName}
            supportedServer={supportedServer}
            serverConnectionDetails={serverConnectionDetails}
            updateServerTested={updateServerTested}
            variant="primary"
          />
        </div>
      )}
    </div>
  );
};

export default React.memo(ServerDetails);
