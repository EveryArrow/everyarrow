import { useMemo, useState } from 'react';
import { toast } from 'sonner';
import useCustomerServers from '../../../../hooks/useCustomerServers';
import useSupportedServers from '../../../../hooks/useSupportedServers';
import { sendEvent } from '../../../../hooks/useBackend';
import { buildServer } from '../../../../utils';
import type { SupportedServer } from '../../../../models/everyarrow/SupportedServer';
import { createCustomerServer } from '../utils';
import {
  copyProjectConnection,
} from '../../../../projects/projectConnectionService';
import { selectCopyReplacementFields } from '../../../../projects/projectConnectionCopy';
import { useProjectConnections } from '../../../../projects/useProjectConnections';

export function useProjectConnectionWorkspace(projectId: string) {
  const projectConnections = useProjectConnections(projectId);
  const customerServers = useCustomerServers();
  const supportedServers = useSupportedServers();
  const [selectedAssociationId, setSelectedAssociationId] = useState<
    string | null
  >(null);
  const [addOpen, setAddOpen] = useState(false);
  const [copyOpen, setCopyOpen] = useState(false);
  const [copyName, setCopyName] = useState('');
  const [copyReplacements, setCopyReplacements] = useState<
    Record<string, string>
  >({});
  const [saving, setSaving] = useState(false);
  const [testing, setTesting] = useState(false);

  const associations = useMemo(
    () => projectConnections.data || [],
    [projectConnections.data]
  );
  const selectedAssociation = associations.find(
    (association) => association.id === selectedAssociationId
  );
  const selectedCustomerServer = customerServers.data?.find(
    (connection) => connection.id === selectedAssociation?.customer_server_id
  );
  const selectedSupportedServer = supportedServers.data?.find(
    (server) => server.id === selectedAssociation?.supported_server_id
  );
  const copyFields = useMemo(
    () =>
      selectedCustomerServer && selectedSupportedServer
        ? selectCopyReplacementFields(
            selectedCustomerServer,
            selectedSupportedServer
          )
        : [],
    [selectedCustomerServer, selectedSupportedServer]
  );

  const refresh = async () => {
    await Promise.all([projectConnections.mutate(), customerServers.mutate()]);
  };

  const add = async (
    supportedServer: SupportedServer | null,
    serverName: string | null,
    connectionDetails: Record<string, string>
  ): Promise<boolean> => {
    if (!supportedServer || !serverName) return false;
    const customerServerId = await createCustomerServer(
      supportedServer,
      serverName,
      connectionDetails
    );
    if (customerServerId == null) return false;
    try {
      await refresh();
      setAddOpen(false);
      toast.success('Connection created. Select it when configuring a surface or pipeline.');
      return true;
    } catch (error) {
      await customerServers.mutate();
      toast.error(
        `Connection created; refreshing the list failed: ${
          error instanceof Error ? error.message : 'Refresh failed.'
        }`
      );
      return false;
    }
  };

  const openCopy = () => {
    if (!selectedAssociation) return;
    setCopyName(`${selectedAssociation.connection_name} Copy`);
    setCopyReplacements({});
    setCopyOpen(true);
  };

  const copy = async () => {
    if (!selectedAssociation) return;
    setSaving(true);
    try {
      await copyProjectConnection({
        projectId,
        sourceCustomerServerId: selectedAssociation.customer_server_id,
        name: copyName,
        replacementProperties: copyReplacements,
        allowedReplacementFields: copyFields,
      });
      await refresh();
      setCopyOpen(false);
      setCopyReplacements({});
      toast.success('Connection copied. Select it when configuring a surface or pipeline.');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Copy failed.');
    } finally {
      setSaving(false);
    }
  };

  const test = async () => {
    if (!selectedCustomerServer || !selectedSupportedServer) {
      toast.error('The selected connection is unavailable for testing.');
      return;
    }
    setTesting(true);
    try {
      const server = buildServer(
        selectedSupportedServer,
        selectedCustomerServer.name,
        { ...selectedCustomerServer.connection_details }
      );
      server.id = selectedCustomerServer.id;
      server.additionalProperties =
        selectedCustomerServer.additional_properties || {};
      await sendEvent(
        null,
        { type: 'test_connection', params: { server } },
        600000
      );
      toast.success('Connection test successful.');
    } catch (error) {
      toast.error(
        `Connection test failed: ${error instanceof Error ? error.message : 'Unknown error.'}`
      );
    } finally {
      setTesting(false);
    }
  };

  return {
    associations,
    selectedAssociation,
    selectedAssociationId,
    setSelectedAssociationId,
    addOpen,
    setAddOpen,
    copyOpen,
    setCopyOpen,
    copyName,
    setCopyName,
    copyReplacements,
    setCopyReplacements,
    copyFields,
    saving,
    testing,
    loading: projectConnections.isLoading || customerServers.isLoading,
    refresh,
    add,
    openCopy,
    copy,
    test,
  };
}
