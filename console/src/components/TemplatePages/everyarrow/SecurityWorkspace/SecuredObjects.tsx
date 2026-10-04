import { useState } from 'react';
import { Link } from 'react-router-dom';
import * as Tabs from '@radix-ui/react-tabs';
import { useConsoleStore } from '../../../../store/consoleStore';
import { useActiveProjectId } from '../../../../projects/useActiveProjectId';
import { useSecuredObjects } from '../../../../hooks/useSecuredObjects';
import { foundryEndpointWorkspaceUrl } from '../Foundry/foundryRoutes';
import {
  protectionLabels,
  protectionModes,
  type ProtectionMode,
  type SecuredObject,
  type SecuredObjectClass,
} from '../../../../services/securedObjects';

const control =
  'rounded border border-slate-300 bg-white px-3 py-2 text-sm disabled:opacity-50';

function ObjectDetails({
  object,
  suffix,
}: {
  object: SecuredObject;
  suffix: string;
}) {
  const endpointId =
    typeof object.details.endpointId === 'string'
      ? object.details.endpointId
      : null;
  return (
    <section
      aria-label="Object details"
      className="space-y-3 rounded border bg-white p-4"
    >
      <h2 className="text-lg font-semibold">{object.name}</h2>
      <p className="break-all font-mono text-sm">{object.identity}</p>
      <dl className="grid gap-2 text-sm sm:grid-cols-2">
        <div>
          <dt className="font-medium">Owner</dt>
          <dd>{object.owner}</dd>
        </div>
        <div>
          <dt className="font-medium">Scope</dt>
          <dd>
            {object.scope}
            {object.projectId && ` · ${object.projectId}`}
          </dd>
        </div>
        <div>
          <dt className="font-medium">Protection</dt>
          <dd>{protectionLabels[object.protectionMode]}</dd>
        </div>
        <div>
          <dt className="font-medium">Status / kind</dt>
          <dd>
            {object.active ? 'Active' : 'Inactive'} · {object.kind}
          </dd>
        </div>
        {Object.entries(object.details).map(([key, value]) => (
          <div key={key}>
            <dt className="font-medium">{key}</dt>
            <dd className="break-all">
              {value === null ? 'Not declared' : String(value)}
            </dd>
          </div>
        ))}
      </dl>
      <p className="text-sm text-slate-600">{object.protectionBasis}</p>
      {object.scalarRequirement && (
        <p className="text-sm">
          Declared key / service target: <code>{object.scalarRequirement}</code>
        </p>
      )}
      <h3 className="font-medium">Capability requirements</h3>
      {object.requirements.length === 0 ? (
        <p>No explicit capability requirement is attached.</p>
      ) : (
        <ul className="space-y-1 text-sm">
          {object.requirements.map((requirement, index) => (
            <li key={`${requirement.key}-${index}`}>
              <code>{requirement.key || 'Missing key'}</code> ·{' '}
              {requirement.required ? 'Required' : 'Optional'} ·{' '}
              {requirement.origin === 'implicit-service-target'
                ? 'Implicit service target'
                : 'Zone requirement'}{' '}
              ·{' '}
              {requirement.catalogMatch
                ? 'Catalog match'
                : 'No active exact catalog match'}
            </li>
          ))}
        </ul>
      )}
      {object.requirementsTruncated && (
        <p role="status">Showing the first 100 requirements.</p>
      )}
      <h3 className="font-medium">Associated role grants</h3>
      <p className="text-sm text-slate-600">
        Grant associations are not an execution decision. Scope, assignments and
        domain checks still apply.
      </p>
      {object.roleGrants.length === 0 ? (
        <p>No associated active role grants in this scope.</p>
      ) : (
        <ul className="space-y-1 text-sm">
          {object.roleGrants.map((grant, index) => (
            <li key={`${grant.roleId}-${grant.capabilityKey}-${index}`}>
              <Link
                to={`/security/roles${suffix}${suffix ? '&' : '?'}role_id=${encodeURIComponent(grant.roleId)}`}
                className="underline"
              >
                {grant.roleName}
              </Link>{' '}
              · <code>{grant.capabilityKey}</code> · {grant.scope}
              {grant.customerId ? ` · customer ${grant.customerId}` : ''}
              {grant.consoleId ? ` · console ${grant.consoleId}` : ''}
            </li>
          ))}
        </ul>
      )}
      {object.roleGrantsTruncated && (
        <p role="status">Showing the first 100 role grants.</p>
      )}
      <div className="flex gap-4 text-sm underline">
        {object.editPath && (
          <Link to={`${object.editPath}${suffix}`}>
            Open Console Navigation editor
          </Link>
        )}
        {object.projectId && endpointId && (
          <Link to={foundryEndpointWorkspaceUrl(object.projectId, endpointId)}>
            Open Foundry endpoint owner
          </Link>
        )}
        <Link to={`/security/roles${suffix}`}>Open Roles</Link>
      </div>
    </section>
  );
}

export default function SecuredObjects() {
  const consoleId = useConsoleStore((state) => state.consoleId);
  const activeProjectId = useActiveProjectId();
  const [projectOnly, setProjectOnly] = useState(true);
  const projectId = projectOnly ? activeProjectId : null;
  const [objectClass, setObjectClass] =
    useState<SecuredObjectClass>('console-zone-item');
  const [draft, setDraft] = useState('');
  const [search, setSearch] = useState('');
  const [protection, setProtection] = useState<ProtectionMode | 'all'>('all');
  const [offset, setOffset] = useState(0);
  const [revision, setRevision] = useState(0);
  const [selectedId, setSelectedId] = useState<string>();
  const { page, error, loading } = useSecuredObjects(
    {
      objectClass,
      console_id: consoleId,
      project_id: projectId,
      search,
      protection,
      offset,
      limit: 25,
    },
    revision
  );
  const selected = page?.rows.find((row) => row.id === selectedId);
  const suffix = projectId
    ? `?project_id=${encodeURIComponent(projectId)}`
    : '';
  return (
    <div className="space-y-4 p-4">
      <h1 className="text-xl font-semibold">Secured Objects</h1>
      <p className="text-sm text-slate-600">
        Inspect objects, their protection metadata and associated grants.
        Permissions are managed in Roles.
      </p>
      <Tabs.Root
        value={objectClass}
        onValueChange={(value) => {
          setObjectClass(value as SecuredObjectClass);
          setOffset(0);
          setSelectedId(undefined);
        }}
      >
        <Tabs.List aria-label="Secured object class" className="flex gap-2">
          <Tabs.Trigger className={control} value="console-zone-item">
            Console Zone Items
          </Tabs.Trigger>
          <Tabs.Trigger className={control} value="registered-event">
            Registered Events
          </Tabs.Trigger>
        </Tabs.List>
        <Tabs.Content value={objectClass} className="space-y-4 pt-4">
          {objectClass === 'registered-event' && (
            <p className="text-sm text-slate-600">
              Shows registered events with verified scope. Entries whose
              ownership cannot be established are withheld.
            </p>
          )}
          <form
            className="flex flex-wrap items-end gap-3"
            onSubmit={(event) => {
              event.preventDefault();
              setSearch(draft.trim());
              setOffset(0);
            }}
          >
            <label className="grid gap-1 text-sm">
              Search identity, name or owner
              <input
                className={control}
                maxLength={120}
                value={draft}
                onChange={(event) => setDraft(event.target.value)}
              />
            </label>
            <button className={control} type="submit">
              Search
            </button>
            <label className="grid gap-1 text-sm">
              Protection
              <select
                className={control}
                value={protection}
                onChange={(event) => {
                  setProtection(event.target.value as ProtectionMode | 'all');
                  setOffset(0);
                }}
              >
                <option value="all">All protection modes</option>
                {protectionModes.map((mode) => (
                  <option key={mode} value={mode}>
                    {protectionLabels[mode]}
                  </option>
                ))}
              </select>
            </label>
            {activeProjectId && (
              <label className="grid gap-1 text-sm">
                Scope
                <select
                  className={control}
                  value={projectOnly ? 'project' : 'console'}
                  onChange={(event) => {
                    setProjectOnly(event.target.value === 'project');
                    setOffset(0);
                  }}
                >
                  <option value="project">Selected project</option>
                  <option value="console">Authorized customer / console</option>
                </select>
              </label>
            )}
            <button
              className={control}
              type="button"
              onClick={() => setRevision((value) => value + 1)}
            >
              Refresh
            </button>
          </form>
          {!consoleId && (
            <p role="status">Select a Console to inspect secured objects.</p>
          )}
          {loading && <p role="status">Loading secured objects…</p>}
          {error && (
            <p role="alert" className="text-red-700">
              {error}
            </p>
          )}
          {page && (
            <>
              <p className="break-all text-xs text-slate-600">
                Console: {page.consoleId} · Customer: {page.customerId}
                {page.projectId && ` · Project: ${page.projectId}`}
              </p>
              <div className="overflow-x-auto rounded border bg-white">
                <table className="w-full text-left text-sm">
                  <caption className="sr-only">
                    {objectClass === 'console-zone-item'
                      ? 'Console Zone Items'
                      : 'Registered Events'}{' '}
                    inventory
                  </caption>
                  <thead>
                    <tr>
                      {[
                        'Object',
                        'Owner',
                        'Scope',
                        'Protection',
                        'Requirements',
                        'Role grants',
                      ].map((heading) => (
                        <th className="p-3" key={heading} scope="col">
                          {heading}
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {page.rows.map((object) => (
                      <tr key={object.id} className="border-t">
                        <td className="p-3">
                          <button
                            className="text-left text-blue-700 underline"
                            onClick={() => setSelectedId(object.id)}
                          >
                            {object.name}
                          </button>
                          <div className="max-w-sm break-all text-xs">
                            {object.identity}
                          </div>
                        </td>
                        <td className="p-3">{object.owner}</td>
                        <td className="p-3">{object.scope}</td>
                        <td className="p-3">
                          {protectionLabels[object.protectionMode]}
                          {!object.active && ' · Inactive'}
                        </td>
                        <td className="p-3">
                          {object.requirements.length}
                          {object.requirementsTruncated && '+'}
                        </td>
                        <td className="p-3">
                          {object.roleGrants.length}
                          {object.roleGrantsTruncated && '+'}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              {!page.rows.length && (
                <p>No objects match these filters in the authorized scope.</p>
              )}
              <div className="flex items-center gap-3">
                <button
                  className={control}
                  disabled={offset === 0}
                  onClick={() => {
                    setOffset(Math.max(0, offset - 25));
                    setSelectedId(undefined);
                  }}
                >
                  Previous
                </button>
                <span>Page {Math.floor(page.offset / page.limit) + 1}</span>
                <button
                  className={control}
                  disabled={!page.hasMore || offset >= 99975}
                  onClick={() => {
                    setOffset(offset + 25);
                    setSelectedId(undefined);
                  }}
                >
                  Next
                </button>
              </div>
              {selected && <ObjectDetails object={selected} suffix={suffix} />}
            </>
          )}
        </Tabs.Content>
      </Tabs.Root>
    </div>
  );
}
