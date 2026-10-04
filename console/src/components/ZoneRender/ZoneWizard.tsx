import { useEffect, useState } from 'react';
import { useSWRConfig } from 'swr';
import { toast } from 'sonner';
import { Button } from '../button';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
} from '../dialog';
import { useConsoleStore } from '../../store/consoleStore';
import {
  createZoneItem,
  loadZoneCreationOptions,
  type ZoneCreationOptions,
  type ZoneAccessChanges,
} from '../../services/zoneItemAccess';
import EditNavigationItemDialog from '../TemplatePages/admin/EditNavigationItemDialog';

// Reuse canonical route/action contracts rather than the retired public-table wizard.
export default function ZoneWizard({
  isOpen,
  onClose,
  zoneTypeId,
  onCreated,
}: {
  isOpen: boolean;
  onClose: () => void;
  zoneTypeId: number;
  onCreated?: () => void;
}) {
  const consoleId = useConsoleStore((state) => state.consoleId);
  const { mutate } = useSWRConfig();
  const [options, setOptions] = useState<ZoneCreationOptions>();
  const [zoneId, setZoneId] = useState('');
  const [sourceId, setSourceId] = useState('');
  const [parentId, setParentId] = useState('');
  const [editing, setEditing] = useState(false);
  const [error, setError] = useState<string>();
  useEffect(() => {
    if (!isOpen) return;
    setOptions(undefined);
    setSourceId('');
    setParentId('');
    setEditing(false);
    setError(undefined);
    const controller = new AbortController();
    let current = true;
    void loadZoneCreationOptions(consoleId, controller).then(
      (value) => {
        if (!current) return;
        setOptions(value);
        const kind = ['', 'NAV_LEVEL_1', 'NAV_LEVEL_2', 'TOOLBAR'][zoneTypeId];
        setZoneId(
          value.zones.find((zone) => !kind || zone.kind === kind)?.id ?? ''
        );
      },
      (failure) => {
        if (current)
          setError(
            failure instanceof Error
              ? failure.message
              : 'Unable to load Console authoring.'
          );
      }
    );
    return () => {
      current = false;
      controller.abort();
    };
  }, [isOpen, consoleId, zoneTypeId]);
  const zone = options?.zones.find((value) => value.id === zoneId);
  const source = options?.items.find((value) => value.id === sourceId);
  const sources =
    options?.items.filter(
      (value) => (value.zoneKind === 'TOOLBAR') === (zone?.kind === 'TOOLBAR')
    ) ?? [];
  const parents =
    options?.items.filter(
      (value) =>
        value.zoneKind === 'NAV_LEVEL_1' ||
        (value.zoneKind === 'NAV_LEVEL_2' &&
          (zone?.kind === 'TOOLBAR' || value.kind === 'NAVIGATION_GROUP'))
    ) ?? [];
  async function save(changes: ZoneAccessChanges) {
    if (!source || !zone)
      throw new Error('Select a source item and destination.');
    await createZoneItem(consoleId, {
      ...changes,
      source_item_id: source.id,
      console_zone_id: zone.id,
      parent_id: zone.kind === 'NAV_LEVEL_1' ? null : parentId,
    });
    // A failed refresh must not invite duplicate creation after a successful write.
    try {
      await mutate((key) => Array.isArray(key) && key[0] === 'get_console');
    } catch {
      toast.warning('Saved. Reload the Console to refresh navigation.');
    }
    window.dispatchEvent(new Event('console-zone-item-saved'));
    onCreated?.();
    onClose();
  }
  return (
    <>
      <Dialog
        open={isOpen && !editing}
        onOpenChange={(open) => {
          if (!open) onClose();
        }}
      >
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Add Console Item</DialogTitle>
            <DialogDescription>
              Choose an existing registered page, group or toolbar action, then
              configure its label and access requirements.
            </DialogDescription>
          </DialogHeader>
          {error && <p role="alert">{error}</p>}
          <label>
            Destination zone
            <select
              aria-label="Destination zone"
              value={zoneId}
              disabled={!options || zoneTypeId !== 0}
              onChange={(event) => {
                setZoneId(event.target.value);
                setSourceId('');
                setParentId('');
              }}
            >
              {options?.zones.map((value) => (
                <option key={value.id} value={value.id}>
                  {value.name || value.kind} ({value.kind})
                </option>
              ))}
            </select>
          </label>
          <label>
            Existing page, group or action
            <select
              aria-label="Existing page, group or action"
              value={sourceId}
              onChange={(event) => setSourceId(event.target.value)}
            >
              <option value="">Select an item</option>
              {sources.map((value) => (
                <option key={value.id} value={value.id}>
                  {value.name} ({value.kind || value.zoneKind})
                </option>
              ))}
            </select>
          </label>
          {zone?.kind !== 'NAV_LEVEL_1' && (
            <label>
              Parent
              <select
                aria-label="Parent"
                value={parentId}
                onChange={(event) => setParentId(event.target.value)}
              >
                <option value="">Select a parent</option>
                {parents.map((value) => (
                  <option key={value.id} value={value.id}>
                    {value.name}
                  </option>
                ))}
              </select>
            </label>
          )}
          <Button
            disabled={
              !source || !zone || (zone.kind !== 'NAV_LEVEL_1' && !parentId)
            }
            onClick={() => setEditing(true)}
          >
            Configure access
          </Button>
        </DialogContent>
      </Dialog>
      <EditNavigationItemDialog
        creating
        open={isOpen && editing}
        item={source ? { id: source.id, name: source.name } : null}
        onOpenChange={(open) => {
          if (!open) onClose();
        }}
        onSave={save}
      />
    </>
  );
}
