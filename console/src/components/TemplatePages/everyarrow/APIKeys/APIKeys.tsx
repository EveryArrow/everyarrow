import { useMemo, useState } from 'react';
import { useToolbarAction } from '../../../../hooks/useToolbarAction';
import { useCustomEventListener } from 'react-custom-events';
import useApiKeysGetAllForUser from '../../../../hooks/useApiKeysGetAllForUser';
import { toast } from 'sonner';
import { deleteApiKey } from '../../../../hooks/useApiKeysDelete';
import AddApiKeyModal from './AddApiKeyModal';
import { KeyRound } from 'lucide-react';
import { confirmAction } from '../../../confirm-action';
import { type EveryArrowGridColumn } from '../../../EveryArrowGrid';
import { EADataWindow } from '../../../EADataWindow';
import type ApiKeyWithApplication from '../../../../models/ApiKeyWithApplication';

const columns: EveryArrowGridColumn<ApiKeyWithApplication>[] = [
  { field: 'name', title: 'Name', minWidth: 200 },
  { field: 'key_prefix', title: 'Key Prefix', minWidth: 150 },
  { field: 'created_at', title: 'Created', type: 'datetime', minWidth: 170 },
  { field: 'updated_at', title: 'Updated', type: 'datetime', minWidth: 170 },
];

export default function APIKeys() {
  const {
    data: apiKeys,
    error,
    isLoading: isApiKeysLoading,
    isValidating,
    mutate,
  } = useApiKeysGetAllForUser();

  const [selectedKey, setSelectedKey] = useState<ApiKeyWithApplication | null>(
    null
  );
  const [addModalOpen, setAddModalOpen] = useState<boolean>(false);

  const dockerCloudKeys = useMemo(
    () =>
      apiKeys?.filter(
        (key) =>
          key.source_reference === 'everyarrow:docker-cloud' ||
          key.source_reference?.startsWith('codex:platform-api-key:') ||
          key.name.toLowerCase().includes('platform key')
      ) ?? [],
    [apiKeys]
  );

  const refresh = () => {
    setSelectedKey(null);
    void mutate();
  };

  // Refresh
  useCustomEventListener('onApiKeysRefreshButtonClick', refresh);

  // Add
  useToolbarAction('onApiKeysAddButtonClick', () => {
    setAddModalOpen(true);
  });

  const handleDelete = async () => {
    if (!selectedKey) {
      toast.warning('Select an API key from the grid');
      return;
    }

    const result = await confirmAction(
      `Are you sure you want to delete the API key "${selectedKey.name}"?`,
      'Confirm Deletion'
    );

    if (result) {
      const success = await deleteApiKey(selectedKey.id);
      if (success) {
        refresh();
      }
    }
  };

  // Delete
  useToolbarAction('onApiKeysDeleteButtonClick', selectedKey ? handleDelete : undefined);

  useCustomEventListener('onAPIKeysGridDelete', () => void handleDelete());

  const handleAddSuccess = () => {
    refresh();
  };

  return (
    <>
      <div className="p-6 space-y-6">
        <div>
          <div>
            <div className="flex items-center gap-2">
              <KeyRound className="h-5 w-5 text-[#FF9935]" />
              <h1 className="text-2xl font-semibold text-foreground">
                API Keys
              </h1>
            </div>
            <p className="mt-1 text-sm text-muted-foreground">
              Create and revoke hosted-platform credentials for local Docker
              clients.
            </p>
          </div>
        </div>
        <div className="bg-white shadow-md rounded-lg">
          <EADataWindow
            ariaLabel="API keys"
            data={dockerCloudKeys}
            columns={columns}
            getRowId={(row) => row.id}
            selection="single"
            pagination={{ pageSize: 10, pageSizes: [5, 10, 20] }}
            loading={isApiKeysLoading || isValidating}
            error={error?.message}
            onSelectionChange={(rows) => setSelectedKey(rows[0] ?? null)}
          />
        </div>
      </div>

      <AddApiKeyModal
        isOpen={addModalOpen}
        onClose={() => setAddModalOpen(false)}
        onSuccess={handleAddSuccess}
      />
    </>
  );
}
