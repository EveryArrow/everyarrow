import { useEffect, useMemo, useState } from 'react';
import { Layers3, Pencil, Save, Search, ShieldCheck, X } from 'lucide-react';
import { toast } from 'sonner';
import { Role } from '../../../models/everyarrow/Role';
import { roleId } from '../../../services/roleManagement';
import {
  CapabilitySurfaceKind,
  getBundleSelectionState,
  isBundleSelected,
  loadCapabilityCatalog,
  loadRoleCapabilitySelection,
  replaceRoleCapabilities,
  SecurityCapability,
  toggleBundleCapabilities,
} from '../../../services/securityCapabilities';

const surfaceLabels: Record<CapabilitySurfaceKind, string> = {
  sidebar: 'Sidebar items',
  toolbar: 'Toolbar items',
  navigation: 'Navigation items',
  service_call: 'Service calls',
  other: 'Other capabilities',
};

export default function RoleCapabilityEditor({
  role,
  onSaved,
}: {
  role: Role;
  onSaved: () => void;
}) {
  const id = roleId(role);
  const [capabilities, setCapabilities] = useState<SecurityCapability[]>([]);
  const [bundles, setBundles] = useState<
    Awaited<ReturnType<typeof loadCapabilityCatalog>>['bundles']
  >([]);
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
  const [originalIds, setOriginalIds] = useState<Set<string>>(new Set());
  const [updatedAt, setUpdatedAt] = useState('');
  const [mutable, setMutable] = useState(false);
  const [editing, setEditing] = useState(false);
  const [search, setSearch] = useState('');
  const [assignedOnly, setAssignedOnly] = useState(false);
  const [surfaceFilter, setSurfaceFilter] = useState<
    CapabilitySurfaceKind | 'all'
  >('all');
  const [namespaceFilter, setNamespaceFilter] = useState('all');
  const [scopeFilter, setScopeFilter] = useState('all');
  const [roleScope, setRoleScope] = useState<string>();
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string>();

  useEffect(() => {
    const controller = new AbortController();
    let active = true;
    setLoading(true);
    setError(undefined);
    loadRoleCapabilitySelection(id, controller)
      .then(async (selection) => [
        await loadCapabilityCatalog(selection.role.console_id, controller),
        selection,
      ] as const)
      .then(([catalog, selection]) => {
        if (!active) return;
        const ids = new Set(selection.capability_ids);
        setCapabilities(catalog.capabilities);
        setBundles(catalog.bundles);
        setSelectedIds(ids);
        setOriginalIds(new Set(ids));
        setUpdatedAt(selection.role.updated_at);
        setRoleScope(selection.role.scope || undefined);
        setMutable(
          selection.role.is_mutable_in_ux && !selection.role.is_system_role
        );
        setEditing(false);
      })
      .catch((requestError) => {
        if (!active) return;
        setError(
          requestError instanceof Error
            ? requestError.message
            : 'Capabilities could not be loaded.'
        );
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
      controller.abort();
    };
  }, [id]);

  const filteredCapabilities = useMemo(() => {
    const query = search.trim().toLowerCase();
    return capabilities.filter((capability) => {
      if (assignedOnly && !selectedIds.has(capability.id)) return false;
      if (
        surfaceFilter !== 'all' &&
        capability.surface_kind !== surfaceFilter
      )
        return false;
      if (
        namespaceFilter !== 'all' &&
        capability.capability_namespace !== namespaceFilter
      )
        return false;
      if (
        scopeFilter !== 'all' &&
        (capability.scope || 'unscoped') !== scopeFilter
      )
        return false;
      return (
        !query ||
        `${capability.capability_name} ${capability.description ?? ''} ${capability.capability_namespace} ${capability.source_secured_object_type_name} ${capability.source_secured_item}`
          .toLowerCase()
          .includes(query)
      );
    });
  }, [
    assignedOnly,
    capabilities,
    namespaceFilter,
    scopeFilter,
    search,
    selectedIds,
    surfaceFilter,
  ]);

  const namespaces = useMemo(
    () =>
      Array.from(
        new Set(capabilities.map((capability) => capability.capability_namespace))
      ).sort((left, right) => left.localeCompare(right)),
    [capabilities]
  );

  const scopes = useMemo(
    () =>
      Array.from(
        new Set(
          capabilities.map((capability) => capability.scope || 'unscoped')
        )
      ).sort((left, right) => left.localeCompare(right)),
    [capabilities]
  );

  const groupedCapabilities = useMemo(() => {
    const groups = new Map<CapabilitySurfaceKind, SecurityCapability[]>();
    filteredCapabilities.forEach((capability) => {
      const group = groups.get(capability.surface_kind) ?? [];
      group.push(capability);
      groups.set(capability.surface_kind, group);
    });
    return Array.from(groups.entries());
  }, [filteredCapabilities]);

  const changed = useMemo(
    () =>
      selectedIds.size !== originalIds.size ||
      Array.from(selectedIds).some((idValue) => !originalIds.has(idValue)),
    [originalIds, selectedIds]
  );

  const save = async () => {
    if (!mutable || !changed) return;
    if (!updatedAt) {
      toast.error('The role version is missing. Refresh the role and try again.');
      return;
    }
    setSaving(true);
    try {
      const bundleKeys = bundles
        .filter((bundle) => isBundleSelected(bundle, selectedIds))
        .map((bundle) => bundle.bundle_key);
      const selection = await replaceRoleCapabilities({
        roleId: id,
        expectedUpdatedAt: updatedAt,
        capabilityIds: Array.from(selectedIds),
        bundleKeys,
      });
      const ids = new Set(selection.capability_ids);
      setSelectedIds(ids);
      setOriginalIds(new Set(ids));
      setUpdatedAt(selection.role.updated_at);
      setEditing(false);
      toast.success(`Access for ${selection.role.name} updated.`);
      onSaved();
    } catch (requestError) {
      toast.error(
        requestError instanceof Error
          ? requestError.message
          : 'Role access could not be updated.'
      );
    } finally {
      setSaving(false);
    }
  };

  const cancel = () => {
    setSelectedIds(new Set(originalIds));
    setEditing(false);
  };

  return (
    <section className="rounded-xl border border-slate-200 bg-white shadow-sm">
      <header className="flex flex-wrap items-center justify-between gap-4 border-b border-slate-200 p-5">
        <div>
          <h2 className="flex items-center gap-2 font-semibold text-slate-900">
            <ShieldCheck className="h-4 w-4" /> Access for {role.role_name}
          </h2>
          <p className="mt-1 text-sm text-slate-500">
            Bundles are shortcuts. The role stores the individual capabilities
            selected below{roleScope ? ` for its ${roleScope} scope` : ''}.
          </p>
        </div>
        <div className="flex items-center gap-2">
          {editing ? (
            <>
              <button
                type="button"
                disabled={saving}
                onClick={cancel}
                className="inline-flex items-center gap-2 rounded-lg border border-slate-300 px-4 py-2 text-sm font-semibold text-slate-700 hover:bg-slate-50 disabled:opacity-50"
              >
                <X className="h-4 w-4" /> Cancel
              </button>
              <button
                type="button"
                disabled={!changed || saving || loading}
                onClick={() => void save()}
                className="inline-flex items-center gap-2 rounded-lg bg-orange-500 px-4 py-2 text-sm font-semibold text-white hover:bg-orange-600 disabled:cursor-not-allowed disabled:opacity-50"
              >
                <Save className="h-4 w-4" />{' '}
                {saving ? 'Saving…' : 'Save access'}
              </button>
            </>
          ) : (
            <button
              type="button"
              disabled={!mutable || loading}
              onClick={() => setEditing(true)}
              className="inline-flex items-center gap-2 rounded-lg bg-orange-500 px-4 py-2 text-sm font-semibold text-white hover:bg-orange-600 disabled:cursor-not-allowed disabled:opacity-50"
            >
              <Pencil className="h-4 w-4" /> Edit access
            </button>
          )}
        </div>
      </header>

      {loading ? (
        <p className="p-5 text-sm text-slate-500">Loading capabilities…</p>
      ) : error ? (
        <p className="p-5 text-sm text-red-700">{error}</p>
      ) : (
        <div className="space-y-6 p-5">
          {!mutable && (
            <p className="rounded-lg bg-slate-100 p-3 text-sm text-slate-600">
              This role is managed by EveryArrow. Its access can be reviewed but
              not changed here.
            </p>
          )}

          {bundles.length > 0 && (
            <div>
              <h3 className="flex items-center gap-2 text-sm font-semibold text-slate-900">
                <Layers3 className="h-4 w-4" /> Capability bundles
              </h3>
              <div className="mt-3 grid gap-3 md:grid-cols-2 xl:grid-cols-3">
                {bundles.map((bundle) => {
                  const selectionState = getBundleSelectionState(
                    bundle,
                    selectedIds
                  );
                  const checked = selectionState === 'all';
                  const selectedCount = bundle.capability_ids.filter((id) =>
                    selectedIds.has(id)
                  ).length;
                  return (
                    <label
                      key={bundle.id}
                      className="flex gap-3 rounded-lg border border-slate-200 p-3"
                    >
                      <input
                        ref={(element) => {
                          if (element) {
                            element.indeterminate = selectionState === 'partial';
                          }
                        }}
                        type="checkbox"
                        checked={checked}
                        aria-checked={
                          selectionState === 'partial' ? 'mixed' : checked
                        }
                        disabled={!mutable || !editing}
                        onChange={(event) =>
                          setSelectedIds((current) =>
                            toggleBundleCapabilities(
                              current,
                              bundle,
                              event.target.checked
                            )
                          )
                        }
                        className="mt-0.5 h-4 w-4 accent-orange-500"
                      />
                      <span>
                        <span className="block text-sm font-medium text-slate-900">
                          {bundle.display_name}
                        </span>
                        <span className="mt-1 block text-xs text-slate-500">
                          {bundle.description ||
                            `${bundle.capability_ids.length} capabilities`}
                        </span>
                        <span className="mt-1 block text-xs font-medium text-slate-600">
                          {selectedCount} of {bundle.capability_ids.length}{' '}
                          selected
                        </span>
                      </span>
                    </label>
                  );
                })}
              </div>
            </div>
          )}

          <div>
            <div className="flex flex-wrap items-center justify-between gap-3">
              <h3 className="text-sm font-semibold text-slate-900">
                Individual capabilities
              </h3>
              <div className="flex flex-wrap items-center gap-2">
                <label className="flex items-center gap-2 rounded-lg border border-slate-200 px-3 py-2 text-sm text-slate-700">
                  <input
                    type="checkbox"
                    checked={assignedOnly}
                    onChange={(event) => setAssignedOnly(event.target.checked)}
                    className="h-4 w-4 accent-orange-500"
                  />
                  Assigned only
                </label>
                <select
                  aria-label="Capability surface"
                  value={surfaceFilter}
                  onChange={(event) =>
                    setSurfaceFilter(
                      event.target.value as CapabilitySurfaceKind | 'all'
                    )
                  }
                  className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm text-slate-700"
                >
                  <option value="all">All surfaces</option>
                  {Object.entries(surfaceLabels).map(([value, label]) => (
                    <option key={value} value={value}>
                      {label}
                    </option>
                  ))}
                </select>
                <select
                  aria-label="Capability scope"
                  value={scopeFilter}
                  onChange={(event) => setScopeFilter(event.target.value)}
                  className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm text-slate-700"
                >
                  <option value="all">All scopes</option>
                  {scopes.map((scope) => (
                    <option key={scope} value={scope}>
                      {scope}
                    </option>
                  ))}
                </select>
                <select
                  aria-label="Capability namespace"
                  value={namespaceFilter}
                  onChange={(event) => setNamespaceFilter(event.target.value)}
                  className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm text-slate-700"
                >
                  <option value="all">All namespaces</option>
                  {namespaces.map((namespace) => (
                    <option key={namespace} value={namespace}>
                      {namespace}
                    </option>
                  ))}
                </select>
                <label className="flex items-center gap-2 rounded-lg border border-slate-200 px-3 py-2">
                  <Search className="h-4 w-4 text-slate-400" />
                  <input
                    value={search}
                    onChange={(event) => setSearch(event.target.value)}
                    placeholder="Search capabilities"
                    className="w-56 border-0 bg-transparent text-sm outline-none"
                  />
                </label>
              </div>
            </div>
            <div className="mt-3 space-y-5">
              {groupedCapabilities.map(([surface, items]) => (
                <div key={surface}>
                  <h4 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
                    {surfaceLabels[surface]}
                  </h4>
                  <div className="grid gap-2 md:grid-cols-2 xl:grid-cols-3">
                    {items
                      .slice()
                      .sort((left, right) =>
                        left.capability_name.localeCompare(
                          right.capability_name
                        )
                      )
                      .map((capability) => (
                        <label
                          key={capability.id}
                          className="flex gap-3 rounded-lg border border-slate-200 p-3"
                        >
                          <input
                            type="checkbox"
                            checked={selectedIds.has(capability.id)}
                            disabled={!mutable || !editing}
                            onChange={(event) =>
                              setSelectedIds((current) => {
                                const next = new Set(current);
                                if (event.target.checked)
                                  next.add(capability.id);
                                else next.delete(capability.id);
                                return next;
                              })
                            }
                            className="mt-0.5 h-4 w-4 accent-orange-500"
                          />
                          <span className="min-w-0">
                            <span className="block truncate text-sm font-medium text-slate-900">
                              {capability.capability_name}
                            </span>
                            <span className="mt-1 block text-xs text-slate-500">
                              {capability.description ||
                                capability.source_secured_item}
                            </span>
                            <span className="mt-1 block text-[11px] text-slate-400">
                              {capability.capability_namespace} ·{' '}
                              {capability.scope || 'unscoped'}
                            </span>
                          </span>
                        </label>
                      ))}
                  </div>
                </div>
              ))}
              {groupedCapabilities.length === 0 && (
                <p className="rounded-lg border border-dashed border-slate-300 p-5 text-center text-sm text-slate-500">
                  No capabilities match this search.
                </p>
              )}
            </div>
          </div>
        </div>
      )}
    </section>
  );
}
