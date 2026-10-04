import { type FormEvent, useEffect, useState } from 'react';
import { Loader2 } from 'lucide-react';
import { Button } from '../../button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '../../dialog';
import IconPickerDropDownComponent from '../../IconPicker';
import type { ConsoleZoneObjectModel } from '../../../models/ConsoleZoneObjectModel';
import { useConsoleStore } from '../../../store/consoleStore';
import {
  loadZoneAccess,
  type ZoneAccessSnapshot,
  type ZoneAccessChanges,
} from '../../../services/zoneItemAccess';

interface EditNavigationItemDialogProps {
  creating?: boolean;
  open: boolean;
  item: ConsoleZoneObjectModel | null;
  onOpenChange(open: boolean): void;
  onSave(changes: ZoneAccessChanges): Promise<void>;
}

export default function EditNavigationItemDialog({
  creating = false,
  open,
  item,
  onOpenChange,
  onSave,
}: EditNavigationItemDialogProps) {
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [icon, setIcon] = useState('');
  const [menuOrder, setMenuOrder] = useState('');
  const [saving, setSaving] = useState(false);
  const consoleId = useConsoleStore((state) => state.consoleId);
  const [snapshot, setSnapshot] = useState<ZoneAccessSnapshot>();
  const [error, setError] = useState<string>();
  const [mode, setMode] =
    useState<ZoneAccessChanges['protectionMode']>('preserve');
  const [capabilityIds, setCapabilityIds] = useState<string[]>([]);
  useEffect(() => {
    setSnapshot(undefined);
    setError(undefined);
    setMode('preserve');
    setCapabilityIds([]);
    if (!open || !item?.id || !consoleId) return;
    const controller = new AbortController();
    let current = true;
    void loadZoneAccess(String(item.id), consoleId, controller).then(
      (value) => {
        if (!current) return;
        setSnapshot(value);
        setName(value.name);
        setDescription(value.description ?? '');
        setIcon(value.icon ?? '');
        setMenuOrder(String(value.order ?? 0));
      },
      (failure: unknown) => {
        if (current)
          setError(
            failure instanceof Error
              ? failure.message
              : 'Unable to load access requirements.'
          );
      }
    );
    return () => {
      current = false;
      controller.abort();
    };
  }, [open, item?.id, consoleId]);

  useEffect(() => {
    if (open && item) {
      setName(item.name ?? '');
      setDescription(item.description ?? '');
      setIcon(item.ui_icon ?? '');
      setMenuOrder(item.menu_order?.toString() ?? '');
    }
  }, [item, open]);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (
      !name.trim() ||
      !snapshot ||
      snapshot.id !== String(item?.id) ||
      snapshot.consoleId !== consoleId
    )
      return;

    setSaving(true);
    try {
      await onSave({
        name: name.trim(),
        description: description.trim() || null,
        ui_icon: icon || null,
        menu_order: menuOrder ? Number(menuOrder) : null,
        revision: snapshot.revision,
        protectionMode: mode,
        capabilityIds,
      });
      onOpenChange(false);
    } catch (failure) {
      setError(
        failure instanceof Error
          ? failure.message
          : 'Unable to save access requirements.'
      );
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>
            {creating ? 'Create Console Item' : 'Edit Console Item'}
          </DialogTitle>
          <DialogDescription>
            {creating
              ? 'Choose the new label, order and access requirements. The selected item supplies its registered route or action and surface restrictions.'
              : 'Update the label, description, icon, order and access requirements. Route and action ownership remain unchanged.'}
          </DialogDescription>
        </DialogHeader>
        <form className="space-y-4" onSubmit={submit}>
          <Field
            id="navigation-name"
            label="Name"
            value={name}
            onChange={setName}
          />
          <Field
            id="navigation-description"
            label="Description"
            value={description}
            onChange={setDescription}
          />
          <div>
            <label className="mb-1.5 block text-sm font-medium text-slate-800">
              Icon
            </label>
            <IconPickerDropDownComponent
              data={{ value: icon, setValue: setIcon }}
            />
          </div>
          <Field
            id="navigation-menu-order"
            label="Menu order"
            type="number"
            value={menuOrder}
            onChange={setMenuOrder}
          />
          <ReadOnlyField label="Route" value={item?.embedded_path} />
          <ReadOnlyField label="Component" value={item?.component_key_name} />
          <p className="text-sm">
            Shared console configuration: {consoleId}. Requirements are
            evaluated for the requesting user, customer and active project.
            Underlying events retain independent authorization.
          </p>
          {snapshot && (
            <p className="text-sm">
              Current:{' '}
              {snapshot.protected === false
                ? 'Explicit public'
                : snapshot.requirements.some(
                      (r) => r.is_active_row && r.is_required
                    )
                  ? 'Required capabilities (all)'
                  : 'Authenticated access'}
              .{' '}
              {snapshot.requirements
                .filter((r) => r.is_active_row && r.is_required)
                .map((r) => r.capability_key || 'Unresolved requirement')
                .join(', ')}
            </p>
          )}
          <label className="block text-sm">
            Access requirements
            <select
              value={mode}
              disabled={!snapshot || saving}
              onChange={(event) => {
                setMode(
                  event.target.value as ZoneAccessChanges['protectionMode']
                );
                setCapabilityIds([]);
              }}
            >
              <option value="preserve">
                Keep existing configuration unchanged
              </option>
              <option value="public">Explicit public access</option>
              <option value="authenticated">
                Authenticated access (no required capabilities)
              </option>
              <option value="capability">
                Require all selected capabilities
              </option>
            </select>
          </label>
          {mode === 'capability' && (
            <label className="block text-sm">
              Registered capabilities (select one or more)
              <select
                multiple
                value={capabilityIds}
                disabled={saving}
                onChange={(event) =>
                  setCapabilityIds(
                    Array.from(
                      event.target.selectedOptions,
                      (option) => option.value
                    )
                  )
                }
                className="h-32 w-full"
              >
                {snapshot?.catalog.map((capability) => (
                  <option key={capability.id} value={capability.id}>
                    {capability.name} ({capability.scope ?? 'scope unspecified'}
                    )
                  </option>
                ))}
              </select>
            </label>
          )}
          {error && <p role="alert">{error}</p>}
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              disabled={saving}
              onClick={() => onOpenChange(false)}
            >
              Cancel
            </Button>
            <Button
              type="submit"
              disabled={
                saving ||
                !snapshot ||
                !name.trim() ||
                (mode === 'capability' && !capabilityIds.length)
              }
            >
              {saving ? <Loader2 className="animate-spin" /> : null}
              {saving ? 'Saving...' : 'Save Changes'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

function Field({
  id,
  label,
  value,
  type = 'text',
  onChange,
}: {
  id: string;
  label: string;
  value: string;
  type?: 'text' | 'number';
  onChange(value: string): void;
}) {
  return (
    <div>
      <label
        htmlFor={id}
        className="mb-1.5 block text-sm font-medium text-slate-800"
      >
        {label}
      </label>
      <input
        id={id}
        type={type}
        value={value}
        onChange={(event) => onChange(event.target.value)}
        className="h-10 w-full rounded-md border border-slate-300 bg-white px-3 text-sm text-slate-900 outline-none transition focus:border-orange-500 focus:ring-2 focus:ring-orange-200"
      />
    </div>
  );
}

function ReadOnlyField({
  label,
  value,
}: {
  label: string;
  value?: string | null | undefined;
}) {
  return (
    <div>
      <div className="mb-1 text-sm font-medium text-slate-700">{label}</div>
      <div className="rounded-md bg-slate-100 px-3 py-2 text-sm text-slate-600">
        {value || 'Not configured'}
      </div>
    </div>
  );
}
