import { useEffect, useMemo, useRef, useState } from 'react';
import {
  categories,
  consoleConfiguration,
  proposedChanges,
  validateDraft,
  type Configuration,
  type Draft,
  type Setting,
  type HistoryEntry,
} from './model';
import { loadConfiguration, saveConfiguration, loadHistory } from './service';

const control =
  'rounded border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 disabled:opacity-50';
const message = (error: unknown) =>
  error instanceof Error
    ? error.message
    : 'Unable to load platform configuration.';

export default function AdminConfiguration() {
  const [snapshot, setSnapshot] = useState<Configuration | null>(null);
  const [draft, setDraft] = useState<Draft>({});
  const [category, setCategory] = useState<string>('Platform');
  const [search, setSearch] = useState('');
  const [modifiedOnly, setModifiedOnly] = useState(false);
  const [review, setReview] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [refresh, setRefresh] = useState(0);
  const [history, setHistory] = useState<HistoryEntry[]>([]);
  const historyController = useRef<AbortController | null>(null);
  const saveController = useRef<AbortController | null>(null);
  const draftRevision = useRef<number | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    setBusy(true);
    setError('');
    void loadConfiguration(controller)
      .then((value) => {
        if (!controller.signal.aborted) setSnapshot(value);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(message(failure));
      })
      .finally(() => {
        if (!controller.signal.aborted) setBusy(false);
      });
    return () => controller.abort();
  }, [refresh]);
  useEffect(
    () => () => {
      saveController.current?.abort();
      historyController.current?.abort();
    },
    []
  );

  const editableRows = useMemo(
    () => (snapshot?.rows ?? []).filter((row) => row.editable && !row.secret),
    [snapshot]
  );
  const changes = useMemo(
    () => proposedChanges(editableRows, draft),
    [editableRows, draft]
  );
  useEffect(() => {
    const warn = (event: BeforeUnloadEvent) => {
      if (changes.length) {
        event.preventDefault();
        event.returnValue = '';
      }
    };
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [changes.length]);
  const rows = editableRows.filter(
    (row) =>
      row.category === category &&
      `${row.label} ${row.name} ${row.owner}`
        .toLowerCase()
        .includes(search.toLowerCase()) &&
      (!modifiedOnly || changes.some((change) => change.row.name === row.name))
  );
  const stale =
    draftRevision.current !== null &&
    snapshot !== null &&
    draftRevision.current !== snapshot.revision;

  function edit(row: Setting, value: string | null) {
    if (busy || !row.editable || row.secret) return;
    draftRevision.current ??= snapshot?.revision ?? null;
    setDraft((previous) => ({ ...previous, [row.name]: value }));
    setNotice('');
  }
  function discard() {
    setDraft({});
    draftRevision.current = null;
    setReview(false);
  }
  async function showHistory() {
    historyController.current?.abort();
    const controller = new AbortController();
    historyController.current = controller;
    try {
      const result = await loadHistory(controller);
      if (!controller.signal.aborted) setHistory(result);
    } catch (failure) {
      if (!controller.signal.aborted) setError(message(failure));
    }
  }
  function stagePrevious(entry: HistoryEntry) {
    if (!snapshot || changes.length || busy) return;
    const previous: Draft = {};
    for (const change of entry.changes) {
      const row = snapshot.rows.find((item) => item.name === change.name);
      if (row?.editable && !row.secret) previous[change.name] = change.previous;
    }
    draftRevision.current = snapshot.revision;
    setDraft(previous);
    setReview(true);
  }
  async function save() {
    if (
      !snapshot ||
      !changes.length ||
      changes.some((change) => change.error) ||
      stale ||
      busy
    )
      return;
    const controller = new AbortController();
    saveController.current = controller;
    setBusy(true);
    setError('');
    try {
      const saved = await saveConfiguration(
        controller,
        snapshot.revision,
        changes.map((change) => ({
          name: change.row.name,
          value: change.value,
        }))
      );
      if (controller.signal.aborted) return;
      setSnapshot(saved);
      discard();
      setNotice(
        `Saved revision ${saved.revision}. Follow the activation requirements below; no containers were restarted.`
      );
    } catch (failure) {
      if (!controller.signal.aborted)
        setError(
          `${message(failure)} Your draft has been retained. Reload before retrying an uncertain save.`
        );
    } finally {
      if (!controller.signal.aborted) setBusy(false);
    }
  }
  function downloadConsole() {
    if (!snapshot) return;
    const url = URL.createObjectURL(
      new Blob([consoleConfiguration(snapshot)], { type: 'application/json' })
    );
    const link = document.createElement('a');
    link.href = url;
    link.download = 'console-managed-configuration.json';
    link.click();
    URL.revokeObjectURL(url);
  }

  return (
    <section
      className="space-y-4 p-5 text-slate-900"
      aria-label="Admin platform configuration"
    >
      <header className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h1 className="text-2xl font-semibold">Admin / Platform</h1>
          <p className="text-sm text-slate-600">
            Docker configuration · AWS, Keycloak and marketing excluded
          </p>
        </div>
        <div className="flex gap-2">
          <button
            className={control}
            disabled={busy}
            onClick={() => setRefresh((value) => value + 1)}
          >
            Reload
          </button>
          <button
            className={control}
            disabled={busy || !changes.length}
            onClick={discard}
          >
            Discard changes
          </button>
          <button
            className={control}
            disabled={
              busy ||
              !changes.length ||
              changes.some((change) => change.error) ||
              stale
            }
            onClick={() => setReview(true)}
          >
            Review {changes.length || ''} changes
          </button>
        </div>
      </header>
      <nav
        aria-label="Configuration categories"
        className="flex flex-wrap gap-2"
      >
        {categories.map((tab) => (
          <button
            key={tab}
            className={`${control} ${category === tab ? 'font-semibold ring-2 ring-blue-500' : ''}`}
            aria-pressed={category === tab}
            onClick={() => setCategory(tab)}
          >
            {tab}
          </button>
        ))}
      </nav>
      {error && (
        <p role="alert" className="rounded bg-red-50 p-3 text-red-800">
          {error}
        </p>
      )}
      {notice && (
        <p role="status" className="rounded bg-green-50 p-3 text-green-900">
          {notice}
        </p>
      )}
      {stale && (
        <div role="alert" className="rounded bg-amber-50 p-3">
          The saved revision changed. Review your retained edits, then{' '}
          <button
            className="underline"
            disabled={busy}
            onClick={() => {
              draftRevision.current = snapshot?.revision ?? null;
              setReview(true);
            }}
          >
            review against this revision
          </button>{' '}
          or discard.
        </div>
      )}
      {snapshot && !snapshot.managedLoadingEnabled && (
        <p className="rounded bg-amber-50 p-3">
          Managed startup loading is not active in this Event Manager. Saved
          values will not apply until the managed runtime is enabled and
          restarted.
        </p>
      )}
      {busy && <p role="status">Loading configuration…</p>}
      {!snapshot ? (
        <p className="rounded border p-4 text-sm text-slate-700">
          {error ? /access denied|administrator/i.test(error)
            ? 'Configuration could not be loaded. Access requires an Installation Owner or EveryArrow administrator. If you already have that role, the matching backend and configuration access migration must be installed.'
            : 'Configuration could not be loaded. Resolve the reported error, then Reload to retrieve values.'
            : 'Configuration values will appear when loading completes.'}
        </p>
      ) : category === 'Overview' ? (
        <div className="space-y-3 rounded border p-4">
          <h2 className="font-semibold">Configuration state</h2>
          <p>
            Saved revision: {snapshot?.revision ?? 'Unavailable'} · This Event
            Manager loaded:{' '}
            {snapshot && snapshot.loadedRevision >= 0
              ? snapshot.loadedRevision
              : 'Not loaded'}
          </p>
          <p>
            {editableRows.length} editable settings · {changes.length} draft
            changes
          </p>
          <p>
            Active values are reported only for this Event Manager. Runner and
            browser activation must be verified on those runtimes. Bootstrap
            credentials and deployment resources keep their existing owners.
          </p>
          <button
            className={control}
            disabled={busy}
            onClick={() => {
              void showHistory();
            }}
          >
            Load change history
          </button>
          <ul className="space-y-3">
            {history.map((entry) => (
              <li key={entry.revision} className="border-t pt-3">
                <strong>Revision {entry.revision}</strong> · {entry.at} ·{' '}
                {entry.actor}
                <ul>
                  {entry.changes.map((change) => (
                    <li key={change.name}>
                      <code>{change.name}</code>:{' '}
                      {change.previous ?? 'Existing source'} →{' '}
                      {change.value ?? 'Existing source'}
                    </li>
                  ))}
                </ul>
                <button
                  className={control}
                  disabled={busy || !!changes.length}
                  onClick={() => stagePrevious(entry)}
                >
                  Stage previous values for review
                </button>
              </li>
            ))}
          </ul>
        </div>
      ) : category === 'Tools' ? (
        <div className="space-y-3 rounded border p-4">
          <h2 className="font-semibold">Apply saved configuration</h2>
          <p>
            Run these commands from the installation directory on the Docker
            host. Review affected services first.
          </p>
          <pre className="overflow-auto rounded bg-slate-100 p-3">
            docker compose restart event-manager dittoe-runner
          </pre>
          <button
            className={control}
            onClick={() => {
              void navigator.clipboard
                .writeText('docker compose restart event-manager dittoe-runner')
                .then(
                  () => setNotice('Command copied.'),
                  () =>
                    setError(
                      'Clipboard unavailable. Select and copy the command.'
                    )
                );
            }}
          >
            Copy restart command
          </button>
          <p>
            For Console changes, download the saved public values, apply them
            with the installer’s apply-console-configuration.mjs tool, then
            recreate Console. No local commands run from this browser.
          </p>
          <pre className="overflow-auto rounded bg-slate-100 p-3">
            {
              'node "<ea-internals>/builds/everyarrow-installer/bin/apply-console-configuration.mjs" "<installation-directory>" "<downloaded-export.json>"\ndocker compose up -d --force-recreate console-ui'
            }
          </pre>
          <button
            className={control}
            disabled={!snapshot || busy}
            onClick={downloadConsole}
          >
            Download saved Console configuration
          </button>
        </div>
      ) : (
        <>
          <div className="flex flex-wrap items-center gap-3">
            <input
              className={`${control} min-w-72`}
              aria-label="Search settings"
              placeholder="Search settings or exact names"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
            />
            <label className="text-sm">
              <input
                type="checkbox"
                checked={modifiedOnly}
                onChange={(event) => setModifiedOnly(event.target.checked)}
              />{' '}
              Modified only
            </label>
            <span className="text-sm text-slate-500">
              {rows.length} settings
            </span>
          </div>
          <div className="overflow-auto rounded border">
            <table
              className="w-full text-left text-sm"
              aria-label={`${category} settings`}
            >
              <thead className="bg-slate-100">
                <tr>
                  {[
                    'Setting',
                    'Active value',
                    'Saved value',
                    'Proposed value',
                    'Applies when',
                    'Status',
                  ].map((label) => (
                    <th key={label} scope="col" className="p-3">
                      {label}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {rows.map((row) => {
                  const modified = changes.some(
                    (change) => change.row.name === row.name
                  );
                  const value = Object.prototype.hasOwnProperty.call(
                    draft,
                    row.name
                  )
                    ? draft[row.name]
                    : row.savedValue;
                  const invalid = modified
                    ? validateDraft(row, value ?? null)
                    : null;
                  return (
                    <tr key={row.name} className="border-t align-top">
                      <th scope="row" className="min-w-64 p-3 font-normal">
                        <details>
                          <summary className="cursor-pointer font-medium">
                            {row.label}
                          </summary>
                          <code className="mt-2 block break-all text-xs">
                            {row.name}
                          </code>
                          <p className="mt-2 text-slate-600">
                            {row.description}
                          </p>
                          <p className="mt-2 text-xs">
                            Owner: {row.owner}
                            <br />
                            Source: {row.source}
                          </p>
                        </details>
                      </th>
                      <td className="max-w-56 break-all p-3">
                        {row.secret
                          ? 'Protected by existing owner'
                          : (row.activeValue ?? 'Not reported')}
                      </td>
                      <td className="max-w-56 break-all p-3">
                        {row.secret
                          ? 'Not displayed'
                          : (row.savedValue ?? 'Existing source')}
                      </td>
                      <td className="min-w-64 p-3">
                        {!row.editable || row.secret ? (
                          <span className="text-slate-500">
                            Managed by existing owner
                          </span>
                        ) : (
                          <>
                            {row.type === 'boolean' ? (
                              <select
                                className={control}
                                aria-label={`Proposed ${row.name}`}
                                disabled={busy}
                                value={value ?? ''}
                                onChange={(event) =>
                                  edit(row, event.target.value || null)
                                }
                              >
                                <option value="">Existing source</option>
                                <option value="true">Enabled</option>
                                <option value="false">Disabled</option>
                              </select>
                            ) : (
                              <input
                                className={`${control} w-full`}
                                aria-label={`Proposed ${row.name}`}
                                aria-invalid={!!invalid}
                                disabled={busy}
                                type={
                                  row.type === 'integer' ? 'number' : 'text'
                                }
                                min={row.minimum}
                                max={row.maximum}
                                value={value ?? ''}
                                placeholder="Existing source"
                                onChange={(event) =>
                                  edit(row, event.target.value)
                                }
                              />
                            )}
                            <button
                              className="mt-1 text-xs text-blue-700 underline"
                              disabled={busy}
                              onClick={() => edit(row, null)}
                            >
                              Reset to existing source
                            </button>
                            {invalid && (
                              <p role="alert" className="mt-1 text-red-700">
                                {invalid}
                              </p>
                            )}
                          </>
                        )}
                      </td>
                      <td className="p-3">{row.activation}</td>
                      <td className="p-3">
                        {modified ? 'Draft change' : row.status}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
            {!rows.length && !busy && (
              <p className="p-4">No settings match this view.</p>
            )}
          </div>
        </>
      )}
      {review && (
        <section
          role="region"
          aria-label="Review configuration changes"
          className="space-y-3 rounded border-2 border-blue-500 bg-white p-4"
        >
          <h2 className="text-lg font-semibold">Review changes</h2>
          <p>
            Save these changes atomically as a new revision. Running services
            retain their loaded values until the listed activation steps are
            completed.
          </p>
          <ul className="space-y-2">
            {changes.map((change) => (
              <li key={change.row.name}>
                <strong>{change.row.label}</strong>:{' '}
                {change.row.savedValue ?? 'Existing source'} →{' '}
                {change.value ?? 'Reset to existing source'} ·{' '}
                {change.row.activation}
                {change.error && <span role="alert"> — {change.error}</span>}
              </li>
            ))}
          </ul>
          <button
            className={control}
            disabled={
              busy ||
              stale ||
              !changes.length ||
              changes.some((change) => change.error)
            }
            onClick={() => {
              void save();
            }}
          >
            Save & prepare activation
          </button>{' '}
          <button
            className={control}
            disabled={busy}
            onClick={() => setReview(false)}
          >
            Continue editing
          </button>
        </section>
      )}
    </section>
  );
}
