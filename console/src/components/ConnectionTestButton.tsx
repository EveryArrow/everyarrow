import React, { useState } from 'react';
import { toast } from 'sonner';
import { sendEvent } from '../hooks/useBackend';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import { buildServer } from '../utils';
import { validateConnectionParams } from './TemplatePages/everyarrow/utils';

interface ConnectionTestButtonProps {
  serverName: string | null;
  supportedServer: SupportedServer | null;
  serverConnectionDetails: Record<string, string>;
  updateServerTested?: ((tested: boolean) => void) | undefined;
  className?: string;
  variant?: 'primary' | 'secondary';
}

const ConnectionTestButton: React.FC<ConnectionTestButtonProps> = ({
  serverName,
  supportedServer,
  serverConnectionDetails,
  updateServerTested,
  className = '',
  variant = 'secondary',
}) => {
  const [isTesting, setIsTesting] = useState(false);

  const handleTestConnection = async () => {
    setIsTesting(true);

    try {
      if (
        !validateConnectionParams(
          serverName,
          supportedServer,
          serverConnectionDetails
        ) ||
        !supportedServer ||
        !serverName
      ) {
        return;
      }

      await sendEvent(
        null,
        {
          type: 'test_connection',
          params: {
            server: buildServer(
              supportedServer,
              serverName,
              serverConnectionDetails
            ),
          },
        },
        600000
      );

      toast.success('Connection Test Successful!');
      updateServerTested?.(true);
    } catch (error) {
      toast.error(
        'Connection Test Failed. Error: ' + (error as Error).message,
        { duration: 3000 }
      );
      updateServerTested?.(false);
    } finally {
      setIsTesting(false);
    }
  };

  return (
    <button
      type="button"
      onClick={handleTestConnection}
      className={`h-11 min-w-[9rem] rounded-md px-6 text-white ${
        isTesting
          ? 'cursor-not-allowed bg-gray-400'
          : variant === 'primary'
            ? 'bg-[#FF9935] hover:bg-[#A7DDE8]'
            : 'bg-gray-700 hover:bg-gray-800'
      } ${className}`}
      disabled={isTesting}
      aria-busy={isTesting}
    >
      {isTesting ? 'Testing...' : 'Test Connection'}
    </button>
  );
};

export default React.memo(ConnectionTestButton);
