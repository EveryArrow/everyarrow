import React from 'react';
import { Card, CardContent } from '../../../../card';
import { Badge } from '../../../../badge';
import { Server, CheckCircle, XCircle } from 'lucide-react';

interface ServerInfo {
  type?: string;
  name?: string;
  isConfigured?: boolean;
}

interface ServerContextProps {
  sourceServer?: ServerInfo;
  targetServer?: ServerInfo;
}

const ServerContext: React.FC<ServerContextProps> = ({
  sourceServer,
  targetServer,
}) => {
  const getStatusBadge = (server?: ServerInfo) => {
    if (server?.isConfigured) {
      return (
        <Badge variant="default" className="bg-green-500 hover:bg-green-600">
          Configured
        </Badge>
      );
    }
    return <Badge variant="destructive">Not Configured</Badge>;
  };

  const getStatusIcon = (server?: ServerInfo) => {
    if (server?.isConfigured) {
      return <CheckCircle className="h-4 w-4 text-green-500" />;
    }
    return <XCircle className="h-4 w-4 text-red-500" />;
  };

  return (
    <Card className="mb-2">
      <CardContent className="py-3">
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {/* Source Server */}
          <div className="flex items-center gap-2">
            <Server className="h-4 w-4 text-blue-500" />
            <span className="font-medium text-sm">Source Server</span>
            {getStatusIcon(sourceServer)}
            <span className="text-sm">{sourceServer?.name || 'Not selected'}</span>
            {getStatusBadge(sourceServer)}
            {sourceServer?.type && (
              <span className="text-xs text-gray-600">Type: {sourceServer.type}</span>
            )}
          </div>

          {/* Target Server */}
          <div className="flex items-center gap-2">
            <Server className="h-4 w-4 text-green-500" />
            <span className="font-medium text-sm">Target Server</span>
            {getStatusIcon(targetServer)}
            <span className="text-sm">{targetServer?.name || 'Not selected'}</span>
            {getStatusBadge(targetServer)}
            {targetServer?.type && (
              <span className="text-xs text-gray-600">Type: {targetServer.type}</span>
            )}
          </div>
        </div>
      </CardContent>
    </Card>
  );
};

export default ServerContext;
