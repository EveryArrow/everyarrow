import { useMemo, useState } from 'react';
import { useToolbarAction } from '../../../hooks/useToolbarAction';
import { toast } from 'sonner';
import { useCustomEventListener } from 'react-custom-events';
import { sendQuery } from '../../../hooks/useBackend';
import {
  saveZoneAccess,
  type ZoneAccessChanges,
} from '../../../services/zoneItemAccess';
import { useConsoleStore } from '../../../store/consoleStore';
import { useSWRConfig } from 'swr';
import { type EveryArrowGridColumn } from '../../EveryArrowGrid';
import { EADataWindow } from '../../EADataWindow';
import {
  requireEveryArrowRows,
  type EveryArrowDataStore,
} from '../../../data/EveryArrowDataStore';
import { useEveryArrowDataStore } from '../../../hooks/useEveryArrowDataStore';
import type { ConsoleZoneObjectModel } from '../../../models/ConsoleZoneObjectModel';
import EditNavigationItemDialog from './EditNavigationItemDialog';
import ZoneWizard from '../../ZoneRender/ZoneWizard';
import { useDevModeStore } from '../../../store/devModeStore';

const columns: EveryArrowGridColumn<ConsoleZoneObjectModel>[] = [
  { field: 'zone_kind', title: 'Zone', minWidth: 150 },
  { field: 'name', title: 'Name', minWidth: 180 },
  { field: 'description', title: 'Description', minWidth: 240 },
  { field: 'embedded_path', title: 'Route', minWidth: 180 },
  { field: 'component_key_name', title: 'Component', minWidth: 180 },
  { field: 'ui_icon', title: 'Icon', minWidth: 130 },
  { field: 'menu_order', title: 'Menu Order', type: 'number', minWidth: 120 },
  { field: 'created_at', title: 'Created', type: 'datetime', minWidth: 170 },
  { field: 'updated_at', title: 'Updated', type: 'datetime', minWidth: 170 },
];

const navigationStore: EveryArrowDataStore<ConsoleZoneObjectModel> = {
  async load(controller) {
    const response = await sendQuery(controller, {
      type: 'get_console_navigation_items',
      params: { console_zone_object_type_id: 1 },
    });
    return requireEveryArrowRows<ConsoleZoneObjectModel>(
      response,
      'get_console_navigation_items'
    );
  },
};

export default function AdminApplications() {
  const { mutate } = useSWRConfig();
  const [createOpen, setCreateOpen] = useState(false);
  const isBuilder = useDevModeStore((state) => state.isBuilder);
  const updateIsBuilder = useDevModeStore((state) => state.updateIsBuilder);
  const [selectedItem, setSelectedItem] =
    useState<ConsoleZoneObjectModel | null>(null);
  const [editOpen, setEditOpen] = useState(false);
  const { data, loading, error, reload } =
    useEveryArrowDataStore(navigationStore);

  useCustomEventListener('onAdminGridRefresh', reload);
  useToolbarAction('onAdminGridNew', () => setCreateOpen(true));
  useToolbarAction('onConsoleBuildModeToggle', () =>
    updateIsBuilder(!isBuilder)
  );
  useToolbarAction(
    'onAdminGridEdit',
    selectedItem ? () => setEditOpen(true) : undefined
  );

  const pagination = useMemo(
    () => ({ pageSize: 10, pageSizes: [5, 10, 20] }),
    []
  );

  const save = async (changes: ZoneAccessChanges) => {
    if (!selectedItem) return;
    try {
      await saveZoneAccess(
        String(selectedItem.id),
        useConsoleStore.getState().consoleId,
        changes
      );
      await mutate(
        (key) => Array.isArray(key) && key[0] === 'get_console'
      ).catch(() => {
        toast.warning(
          'Saved. Reload the Console to refresh navigation access.'
        );
      });
      window.dispatchEvent(new Event('console-zone-item-saved'));
      setSelectedItem(null);
      reload();
      toast.success('Console navigation updated.');
    } catch (requestError) {
      const message =
        requestError instanceof Error
          ? requestError.message
          : 'Unable to update console navigation.';
      toast.error(message);
      throw requestError;
    }
  };

  return (
    <>
      <p className="text-sm mb-3">
        Build mode is {isBuilder ? 'on' : 'off'}. Use the Console toolbar to add
        an item or toggle build mode.
      </p>
      <EADataWindow
        ariaLabel="Console navigation"
        data={data}
        columns={columns}
        getRowId={(row) => row.id ?? row.name ?? ''}
        selection="single"
        pagination={pagination}
        responsive="scroll"
        loading={loading}
        error={error?.message}
        onSelectionChange={(rows) => setSelectedItem(rows[0] ?? null)}
        onRowOpen={(row) => {
          setSelectedItem(row);
          setEditOpen(true);
        }}
      />
      <EditNavigationItemDialog
        open={editOpen}
        item={selectedItem}
        onOpenChange={setEditOpen}
        onSave={save}
      />
      <ZoneWizard
        isOpen={createOpen}
        onClose={() => setCreateOpen(false)}
        zoneTypeId={0}
        onCreated={reload}
      />
    </>
  );
}
