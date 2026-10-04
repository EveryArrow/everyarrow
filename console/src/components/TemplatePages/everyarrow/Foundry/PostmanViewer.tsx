import { useState, useMemo, useEffect, useRef, type ReactNode } from 'react';
import { needsExactNumberText, parseFoundryDisplayJson } from './foundryJson';
import { buildFoundryRequestUrl, readFoundryQueryParameters } from './foundryRequest';
import { sendFoundryRequest, type FoundryBrowserResponse } from './sendFoundryRequest';
import type { FoundrySentRequest } from './FoundryRequestResults';
import {
  ChevronDown,
  ChevronRight,
  FolderOpen,
  Folder,
  Copy,
  Check,
  Play,
  Loader2,
  Lock,
  Globe,
  Terminal,
} from 'lucide-react';


// ── Method style map ──────────────────────────────────────────────────────────
const METHOD_MAP: Record<string, { pill: string; text: string; bar: string }> = {
  GET:    { pill: 'bg-emerald-500/10 text-emerald-600 dark:text-emerald-400 ring-1 ring-inset ring-emerald-600/20', text: 'text-emerald-600 dark:text-emerald-400', bar: 'bg-emerald-500/8 border-l-2 border-emerald-500' },
  POST:   { pill: 'bg-sky-500/10 text-sky-600 dark:text-sky-400 ring-1 ring-inset ring-sky-600/20',                text: 'text-sky-600 dark:text-sky-400',           bar: 'bg-sky-500/8 border-l-2 border-sky-500' },
  PATCH:  { pill: 'bg-amber-500/10 text-amber-600 dark:text-amber-400 ring-1 ring-inset ring-amber-600/20',        text: 'text-amber-600 dark:text-amber-400',       bar: 'bg-amber-500/8 border-l-2 border-amber-500' },
  PUT:    { pill: 'bg-orange-500/10 text-orange-600 dark:text-orange-400 ring-1 ring-inset ring-orange-500/20',    text: 'text-orange-600 dark:text-orange-400',     bar: 'bg-orange-500/8 border-l-2 border-orange-500' },
  DELETE: { pill: 'bg-red-500/10 text-red-600 dark:text-red-400 ring-1 ring-inset ring-red-600/20',               text: 'text-red-600 dark:text-red-400',           bar: 'bg-red-500/8 border-l-2 border-red-500' },
};
function mStyle(m: string) {
  return METHOD_MAP[m] ?? { pill: 'bg-muted text-muted-foreground ring-1 ring-inset ring-border', text: 'text-muted-foreground', bar: '' };
}
function statusStyle(code: number) {
  if (code >= 200 && code < 300) return 'bg-emerald-500/10 text-emerald-600 dark:text-emerald-400 ring-1 ring-inset ring-emerald-600/20';
  if (code >= 300 && code < 400) return 'bg-sky-500/10 text-sky-500 ring-1 ring-inset ring-sky-500/20';
  if (code >= 400 && code < 500) return 'bg-amber-500/10 text-amber-600 dark:text-amber-400 ring-1 ring-inset ring-amber-600/20';
  return 'bg-red-500/10 text-red-600 dark:text-red-400 ring-1 ring-inset ring-red-600/20';
}

// ── JSON tokenizer (no dangerouslySetInnerHTML) ───────────────────────────────
type JTok = { text: string; cls: string };
function tokenizeJson(raw: string): JTok[] {
  const out: JTok[] = [];
  let i = 0;
  while (i < raw.length) {
    const ch = raw[i];
    if (ch === '"') {
      let j = i + 1;
      while (j < raw.length) {
        if (raw[j] === '\\') { j += 2; continue; }
        if (raw[j] === '"') { j++; break; }
        j++;
      }
      const str = raw.slice(i, j);
      let k = j;
      while (k < raw.length && (raw[k] === ' ' || raw[k] === '\t')) k++;
      out.push({ text: str, cls: raw[k] === ':' ? 'text-sky-400' : 'text-emerald-400' });
      i = j;
    } else if (ch === '-' ? (i + 1 < raw.length && raw[i + 1] >= '0' && raw[i + 1] <= '9') : (ch >= '0' && ch <= '9')) {
      let j = i + 1;
      while (j < raw.length && /[\d.eE+-]/.test(raw[j])) j++;
      out.push({ text: raw.slice(i, j), cls: 'text-amber-400' });
      i = j;
    } else if (raw.startsWith('true', i))  { out.push({ text: 'true',  cls: 'text-purple-400' }); i += 4; }
    else if (raw.startsWith('false', i))   { out.push({ text: 'false', cls: 'text-purple-400' }); i += 5; }
    else if (raw.startsWith('null', i))    { out.push({ text: 'null',  cls: 'text-slate-500'  }); i += 4; }
    else {
      out.push({ text: ch, cls: '{[,]}:'.includes(ch) ? 'text-slate-400' : 'text-slate-600' });
      i++;
    }
  }
  return out;
}

function SyntaxJson({ value }: { value: string }) {
  const lineTokens = useMemo<JTok[][]>(() => {
    const toks = tokenizeJson(value);
    const lines: JTok[][] = [[]];
    let li = 0;
    for (const tok of toks) {
      const parts = tok.text.split('\n');
      for (let p = 0; p < parts.length; p++) {
        if (p > 0) { lines.push([]); li++; }
        if (parts[p]) lines[li].push({ text: parts[p], cls: tok.cls });
      }
    }
    return lines;
  }, [value]);

  return (
    <div className="font-mono text-xs leading-[1.7] select-text">
      {lineTokens.map((toks, i) => (
        <div key={i} className="flex hover:bg-white/[0.03] rounded px-1">
          <span className="select-none text-slate-700 w-7 text-right shrink-0 pr-4 tabular-nums">
            {i + 1}
          </span>
          <span className="whitespace-pre">
            {toks.map((t, j) => <span key={j} className={t.cls}>{t.text}</span>)}
          </span>
        </div>
      ))}
    </div>
  );
}

// ── Reusable copy button ──────────────────────────────────────────────────────
function CopyBtn({ text, className = '' }: { text: string; className?: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <button
      onClick={() => { navigator.clipboard.writeText(text); setCopied(true); setTimeout(() => setCopied(false), 1500); }}
      className={`transition-colors ${className}`}
      title="Copy"
    >
      {copied ? <Check className="h-3.5 w-3.5 text-emerald-500" /> : <Copy className="h-3.5 w-3.5" />}
    </button>
  );
}

// ── Section label ─────────────────────────────────────────────────────────────
function SectionLabel({ children }: { children: ReactNode }) {
  return (
    <h3 className="text-[10px] font-semibold text-muted-foreground/70 uppercase tracking-[0.14em] mb-3">
      {children}
    </h3>
  );
}

// ── Dark code block wrapper ───────────────────────────────────────────────────
function CodeBlock({ title, copyText, children }: { title: string; copyText: string; children: ReactNode }) {
  return (
    <div className="rounded-lg overflow-hidden border border-slate-700/40 bg-[#0d1117]">
      <div className="flex items-center justify-between px-4 py-2 border-b border-slate-700/40">
        <span className="text-[10px] font-semibold uppercase tracking-widest text-slate-500">{title}</span>
        <CopyBtn text={copyText} className="text-slate-600 hover:text-slate-300" />
      </div>
      <div className="p-4 overflow-auto max-h-64">{children}</div>
    </div>
  );
}

// ── Metadata description parser ───────────────────────────────────────────────
// Renders **Key:** `value` patterns as info pills + **Parameters:** markdown table
function DescriptionMeta({ raw }: { raw: string }) {
  const metaRe = /\*\*([^*:]+):?\*\*:?\s*`?([^`\n*]+)`?/g;
  const entries: { key: string; val: string }[] = [];
  let m: RegExpExecArray | null;
  while ((m = metaRe.exec(raw)) !== null) {
    entries.push({ key: m[1].trim(), val: m[2].trim() });
  }

  // Parse **Parameters:** markdown table
  const tableMatch = raw.match(/\*\*Parameters:\*\*\n((?:\|.+\n?)+)/);
  let paramRows: string[][] = [];
  if (tableMatch) {
    paramRows = tableMatch[1]
      .split('\n')
      .filter(l => l.trim().startsWith('|'))
      .filter(l => !/^\|[\s|:-]+\|/.test(l))   // skip separator rows
      .map(l => l.split('|').slice(1, -1).map(cell => cell.trim()));
  }

  return (
    <div>
      {entries.length > 0 && (
        <div className="flex flex-wrap gap-2 mt-3">
          {entries.map(({ key, val }) => (
            <div key={key} className="flex items-center gap-1.5 bg-muted/60 border border-border rounded-md px-2.5 py-1.5 text-xs">
              <span className="text-muted-foreground font-medium">{key}</span>
              <span className="text-foreground font-mono text-[11px]">{val}</span>
            </div>
          ))}
        </div>
      )}
      {paramRows.length > 1 && (
        <div className="mt-4">
          <p className="text-[10px] font-semibold text-muted-foreground uppercase tracking-wider mb-2">Parameters</p>
          <div className="rounded-lg border border-border overflow-hidden">
            <table className="w-full text-xs table-fixed">
              <colgroup>
                <col className="w-[28%]" />
                <col className="w-[18%]" />
                <col className="w-[54%]" />
              </colgroup>
              <thead className="bg-muted/40">
                <tr>
                  {paramRows[0].map((h, i) => (
                    <th key={i} className="text-left px-4 py-2.5 font-semibold text-muted-foreground/70 border-b border-border truncate">{h}</th>
                  ))}
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {paramRows.slice(1).map((row, ri) => (
                  <tr key={ri} className="hover:bg-muted/20">
                    {row.map((cell, ci) => (
                      <td key={ci} className="px-4 py-2.5 text-foreground">
                        {ci === 0
                          ? <code className="font-mono text-[11px] bg-muted/60 px-1.5 py-0.5 rounded">{cell.replace(/`/g, '')}</code>
                          : cell.replace(/`/g, '')}
                      </td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}

function parseJsonValue(raw: string | null | undefined): unknown | null {
  if (!raw) {
    return null;
  }
  try {
    return parseFoundryDisplayJson(raw);
  } catch {
    return null;
  }
}

function describeValueType(value: unknown): string {
  if (value === null) return 'null';
  if (Array.isArray(value)) return 'array';
  if (typeof value === 'object') return 'object';
  return typeof value;
}

function summarizeValue(value: unknown): string {
  if (value === null) return 'null';
  if (Array.isArray(value)) {
    return `${value.length} item${value.length === 1 ? '' : 's'}`;
  }
  if (typeof value === 'object') {
    return `${Object.keys(value as Record<string, unknown>).length} field${Object.keys(value as Record<string, unknown>).length === 1 ? '' : 's'}`;
  }
  if (typeof value === 'string') {
    return value.length > 48 ? `${value.slice(0, 45)}...` : value;
  }
  return String(value);
}

function inferArrayItemShape(value: unknown[]): string {
  if (value.length === 0) {
    return 'empty';
  }
  const firstNonNull = value.find((entry) => entry !== null && entry !== undefined);
  if (firstNonNull === undefined) {
    return 'null';
  }
  if (Array.isArray(firstNonNull)) {
    return 'array';
  }
  if (typeof firstNonNull === 'object') {
    return `object (${Object.keys(firstNonNull as Record<string, unknown>).length} fields)`;
  }
  return typeof firstNonNull;
}

function ResponseSummary({ value }: { value: unknown }) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    return null;
  }

  const objectValue = value as Record<string, unknown>;
  const cards = [
    { label: 'Top level', value: `${Object.keys(objectValue).length} field${Object.keys(objectValue).length === 1 ? '' : 's'}` },
    objectValue.status !== undefined ? { label: 'Status', value: summarizeValue(objectValue.status) } : null,
    objectValue.message !== undefined ? { label: 'Message', value: summarizeValue(objectValue.message) } : null,
    objectValue.data !== undefined ? { label: 'Data', value: `${describeValueType(objectValue.data)} · ${summarizeValue(objectValue.data)}` } : null,
  ].filter(Boolean) as Array<{ label: string; value: string }>;

  if (cards.length === 0) {
    return null;
  }

  return (
    <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-4">
      {cards.map((card) => (
        <div key={card.label} className="rounded-lg border border-border bg-muted/20 px-4 py-3">
          <p className="text-[10px] font-semibold uppercase tracking-[0.12em] text-muted-foreground/70">
            {card.label}
          </p>
          <p className="mt-1 text-sm font-medium text-foreground break-words">
            {card.value}
          </p>
        </div>
      ))}
    </div>
  );
}

function ResponseShapeTable({ value }: { value: unknown }) {
  if (value === null || value === undefined) {
    return null;
  }

  const rows: Array<{ field: string; type: string; notes: string }> = [];

  if (Array.isArray(value)) {
    rows.push({
      field: '[]',
      type: 'array',
      notes: inferArrayItemShape(value),
    });
  } else if (typeof value === 'object') {
    const objectValue = value as Record<string, unknown>;
    for (const [key, entry] of Object.entries(objectValue)) {
      const type = describeValueType(entry);
      let notes = '';
      if (Array.isArray(entry)) {
        notes = inferArrayItemShape(entry);
      } else if (entry && typeof entry === 'object') {
        notes = `${Object.keys(entry as Record<string, unknown>).length} nested field${Object.keys(entry as Record<string, unknown>).length === 1 ? '' : 's'}`;
      } else {
        notes = summarizeValue(entry);
      }
      rows.push({ field: key, type, notes });
    }
  } else {
    rows.push({
      field: 'value',
      type: describeValueType(value),
      notes: summarizeValue(value),
    });
  }

  if (rows.length === 0) {
    return null;
  }

  return (
    <div className="rounded-lg border border-border overflow-hidden">
      <table className="w-full text-xs">
        <thead className="bg-muted/40">
          <tr>
            <th className="text-left px-4 py-2.5 font-semibold text-muted-foreground/70 border-b border-border w-[34%]">
              Field
            </th>
            <th className="text-left px-4 py-2.5 font-semibold text-muted-foreground/70 border-b border-border w-[18%]">
              Type
            </th>
            <th className="text-left px-4 py-2.5 font-semibold text-muted-foreground/70 border-b border-border">
              Notes
            </th>
          </tr>
        </thead>
        <tbody className="divide-y divide-border">
          {rows.map((row) => (
            <tr key={row.field} className="hover:bg-muted/20 transition-colors">
              <td className="px-4 py-2.5 font-mono font-medium text-foreground">
                {row.field}
              </td>
              <td className="px-4 py-2.5">
                <span className="inline-flex rounded bg-muted px-2 py-0.5 font-mono text-[11px] text-muted-foreground">
                  {row.type}
                </span>
              </td>
              <td className="px-4 py-2.5 text-muted-foreground">
                {row.notes}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

// ── Body editor: form fields + raw JSON toggle ───────────────────────────────
type FieldKind = 'string' | 'number' | 'boolean' | 'complex' | 'null';
interface FieldEntry { key: string; value: string; kind: FieldKind }

function parseFields(json: string): FieldEntry[] | null {
  try {
    // Keep precise supplied numbers in the raw editor rather than rounding during form initialization.
    if (needsExactNumberText(json)) return null;
    const obj = JSON.parse(json);
    if (typeof obj !== 'object' || obj === null || Array.isArray(obj)) return null;
    return Object.entries(obj).map(([key, val]): FieldEntry => {
      if (val === null)              return { key, value: '',                      kind: 'null' };
      if (typeof val === 'boolean')  return { key, value: String(val),             kind: 'boolean' };
      if (typeof val === 'number')   return { key, value: String(val),             kind: 'number' };
      if (typeof val === 'string')   return { key, value: val,                     kind: 'string' };
      return                                { key, value: JSON.stringify(val, null, 2), kind: 'complex' };
    });
  } catch { return null; }
}

export interface PostmanItemBody {
  name?: string;
  request?: { body?: { raw?: string }; method?: string; url?: string | { raw?: string } };
  item?: PostmanItemBody[];
}

export function sortPostmanItems(items: PostmanItemBody[]): PostmanItemBody[] {
  const requestUrl = (item: PostmanItemBody) => {
    const url = item.request?.url;
    return typeof url === 'string' ? url : url?.raw ?? '';
  };
  return items
    .map(item => item.item ? { ...item, item: sortPostmanItems(item.item) } : item)
    .sort((left, right) =>
      (left.name ?? '').localeCompare(right.name ?? '', 'en', { sensitivity: 'base' }) ||
      (left.name ?? '').localeCompare(right.name ?? '', 'en') ||
      (left.request?.method ?? '').localeCompare(right.request?.method ?? '', 'en') ||
      requestUrl(left).localeCompare(requestUrl(right), 'en')
    );
}

function flattenRequests(items: PostmanItemBody[]): PostmanItemBody[] {
  const requests: PostmanItemBody[] = [];
  for (const item of items) {
    if (item?.request) {
      requests.push(item);
      continue;
    }
    if (Array.isArray(item?.item)) {
      requests.push(...flattenRequests(item.item));
    }
  }
  return requests;
}

function buildFromFields(fields: FieldEntry[]): string {
  const entries = fields.map(f => {
    let value: string;
    switch (f.kind) {
      case 'boolean': value = f.value === 'true' ? 'true' : 'false'; break;
      case 'number': value = /^-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?$/.test(f.value)
        ? f.value : 'null'; break;
      case 'complex':
        try { JSON.parse(f.value); value = f.value; }
        catch { value = JSON.stringify(f.value); }
        break;
      case 'null': value = f.value === '' ? 'null' : JSON.stringify(f.value); break;
      default: value = JSON.stringify(f.value);
    }
    return `  ${JSON.stringify(f.key)}: ${value}`;
  });
  return `{\n${entries.join(',\n')}\n}`;
}

const INPUT_CLS = 'w-full font-mono text-xs bg-card border border-border rounded-lg px-3 py-[7px] text-foreground placeholder:text-muted-foreground/30 focus:outline-none focus:ring-2 focus:ring-[#FF9935]/30 focus:border-[#FF9935] transition-colors';
const DARK_CLS  = 'w-full font-mono text-xs bg-[#0d1117] border border-slate-700/40 rounded-lg px-3 py-2 text-slate-300 focus:outline-none focus:ring-2 focus:ring-[#FF9935]/20 focus:border-[#FF9935]/50 transition-colors resize-none leading-relaxed';

function BodyEditor({ templateBody, onBodyChange }: { templateBody: string; onBodyChange: (s: string) => void }) {
  const initialFields = useMemo(() => parseFields(templateBody), [templateBody]);
  const canForm = initialFields !== null;

  const [mode, setMode]     = useState<'form' | 'raw'>(canForm ? 'form' : 'raw');
  const [fields, setFields] = useState<FieldEntry[]>(initialFields ?? []);
  const [raw, setRaw]       = useState(templateBody);

  // Reset when the selected endpoint changes
  useEffect(() => {
    const f = parseFields(templateBody);
    setFields(f ?? []);
    setRaw(templateBody);
    setMode(f ? 'form' : 'raw');
    onBodyChange(templateBody);
  }, [templateBody, onBodyChange]);

  const updateField = (i: number, value: string) => {
    const next = fields.map((f, idx) => (idx === i ? { ...f, value } : f));
    setFields(next);
    const json = buildFromFields(next);
    setRaw(json);
    onBodyChange(json);
  };

  const switchMode = (m: 'form' | 'raw') => {
    if (m === 'form') {
      const parsed = parseFields(raw);
      if (!parsed) return;
      setFields(parsed);
    }
    setMode(m);
  };

  const handleRaw = (v: string) => { setRaw(v); onBodyChange(v); };

  return (
    <div className="px-5 py-4 border-b border-border">
      <div className="flex items-center justify-between mb-3">
        <span className="text-[10px] font-semibold text-muted-foreground/60 uppercase tracking-[0.14em]">Body</span>
        {canForm && (
          <div className="flex rounded-md overflow-hidden border border-border">
            {(['form', 'raw'] as const).map(m => (
              <button
                key={m}
                onClick={() => switchMode(m)}
                className={`px-2.5 py-[3px] text-[10px] font-semibold uppercase tracking-wide transition-colors capitalize ${
                  mode === m ? 'bg-[#FF9935] text-white' : 'text-muted-foreground hover:text-foreground'
                }`}
              >
                {m}
              </button>
            ))}
          </div>
        )}
      </div>

      {mode === 'form' ? (
        <div className="space-y-3">
          {fields.map((f, i) => (
            <div key={f.key}>
              <div className="flex items-center gap-1.5 mb-1.5">
                <span className="text-[11px] font-mono font-medium text-foreground/80">{f.key}</span>
                <span className="text-[9px] px-1.5 py-px rounded bg-muted text-muted-foreground/60 uppercase tracking-wide">
                  {f.kind === 'null' ? 'any' : f.kind}
                </span>
              </div>
              {f.kind === 'boolean' ? (
                <div className="flex gap-2">
                  {['true', 'false'].map(opt => (
                    <button
                      key={opt}
                      onClick={() => updateField(i, opt)}
                      className={`flex-1 py-[7px] text-xs font-semibold rounded-lg border transition-colors ${
                        f.value === opt
                          ? opt === 'true'
                            ? 'bg-emerald-500/10 border-emerald-500/40 text-emerald-600 dark:text-emerald-400'
                            : 'bg-red-500/10 border-red-500/40 text-red-600 dark:text-red-400'
                          : 'border-border text-muted-foreground hover:bg-muted/40'
                      }`}
                    >
                      {opt}
                    </button>
                  ))}
                </div>
              ) : f.kind === 'complex' ? (
                <textarea
                  value={f.value}
                  onChange={e => updateField(i, e.target.value)}
                  rows={3}
                  spellCheck={false}
                  className={DARK_CLS}
                />
              ) : (
                <input
                  type={f.kind === 'number' ? 'number' : 'text'}
                  value={f.value}
                  placeholder={f.kind === 'null' ? 'null' : f.kind === 'string' ? `"${f.key}"` : '0'}
                  onChange={e => updateField(i, e.target.value)}
                  className={INPUT_CLS}
                />
              )}
            </div>
          ))}
          {fields.length === 0 && (
            <p className="text-xs text-muted-foreground/50 text-center py-2">No fields in template</p>
          )}
        </div>
      ) : (
        <textarea
          value={raw}
          onChange={e => handleRaw(e.target.value)}
          rows={9}
          spellCheck={false}
          className={DARK_CLS}
        />
      )}
    </div>
  );
}

/* eslint-disable @typescript-eslint/no-explicit-any */
interface PostmanViewerProps {
  collection: any;
  defaultBaseUrl?: string;
  defaultApiKey?: string;
  apiKeyLabel?: string;
  renderDefinition?: (request: PostmanItemBody, tab: 'schema' | 'function') => ReactNode;
  renderResults?: (request: PostmanItemBody, sent: FoundrySentRequest, onResponse: (response: FoundryBrowserResponse) => void) => ReactNode;
  selectedRequest?: PostmanItemBody | null | undefined;
  onSelectRequest?: (request: PostmanItemBody) => void;
}

// ── Main viewer ───────────────────────────────────────────────────────────────
function PostmanViewer({
  collection,
  defaultBaseUrl: baseUrlOverride,
  defaultApiKey = '',
  apiKeyLabel = 'API Key',
  renderDefinition,
  renderResults,
  selectedRequest: controlledRequest,
  onSelectRequest,
}: PostmanViewerProps) {
  const collectionItems = useMemo(() => {
    return sortPostmanItems(Array.isArray(collection?.item) ? collection.item : []);
  }, [collection]);

  const collectionVariables = useMemo(() => {
    return Array.isArray(collection?.variable) ? collection.variable : [];
  }, [collection]);

  const flattenedRequests = useMemo(() => flattenRequests(collectionItems), [collectionItems]);


  const initialExpanded = useMemo(() => {
    const s = new Set<string>();
    collectionItems.forEach((_: any, i: number) => s.add(String(i)));
    return s;
  }, [collectionItems]);

  const defaultBaseUrl = useMemo(() => {
    const v = collectionVariables.find((x: any) => x.key === 'baseUrl');
    return baseUrlOverride || v?.value || '';
  }, [baseUrlOverride, collectionVariables]);

  const [expandedFolders, setExpandedFolders] = useState<Set<string>>(initialExpanded);
  const [localRequest, setSelectedRequest] = useState<PostmanItemBody | null>(null);
  const selectedRequest = controlledRequest === undefined ? localRequest : controlledRequest;
  const [endpointTab, setEndpointTab] = useState<'request' | 'schema' | 'function'>('request');
  useEffect(() => { setEndpointTab('request'); }, [selectedRequest]);
  const [rawMode, setRawMode] = useState(false);
  const [baseUrl, setBaseUrl] = useState(defaultBaseUrl);
  const [apiKey, setApiKey] = useState(defaultApiKey);

  useEffect(() => {
    setBaseUrl(defaultBaseUrl);
  }, [defaultBaseUrl]);

  useEffect(() => {
    setApiKey(defaultApiKey);
  }, [defaultApiKey]);

  const toggle = (path: string) =>
    setExpandedFolders(prev => {
      const next = new Set(prev);
      next.has(path) ? next.delete(path) : next.add(path);
      return next;
    });

  const renderItem = (item: any, path: string, depth: number): ReactNode => {
    if (item.request) {
      const method = item.request.method || 'GET';
      const ms = mStyle(method);
      const sel = selectedRequest === item;
      return (
        <button
          key={path}
          onClick={() => { setSelectedRequest(item); setEndpointTab('request'); onSelectRequest?.(item); }}
          style={{ paddingLeft: `${depth * 12 + 10}px` }}
          className={`group relative flex items-center gap-2 w-full text-left pr-3 py-[5px] rounded-md text-xs transition-all ${
            sel ? 'bg-[#FF9935]/10 font-medium text-foreground' : 'text-muted-foreground hover:text-foreground hover:bg-accent'
          }`}
        >
          {sel && <span className="absolute left-0 top-1 bottom-1 w-0.5 bg-[#FF9935] rounded-full" />}
          <span className={`shrink-0 text-[9px] font-bold tracking-wider px-[5px] py-[2px] rounded uppercase ${ms.pill}`}>
            {method}
          </span>
          <span className="truncate">{item.name}</span>
        </button>
      );
    }
    if (item.item && Array.isArray(item.item)) {
      const open = expandedFolders.has(path);
      return (
        <div key={path}>
          <button
            onClick={() => toggle(path)}
            style={{ paddingLeft: `${depth * 12 + 8}px` }}
            className="flex items-center gap-2 w-full pr-3 py-[7px] text-[10px] font-semibold uppercase tracking-widest text-muted-foreground hover:text-foreground transition-colors"
          >
            {open ? <ChevronDown className="h-3 w-3 shrink-0" /> : <ChevronRight className="h-3 w-3 shrink-0" />}
            {open ? <FolderOpen className="h-3.5 w-3.5 text-[#FF9935] shrink-0" /> : <Folder className="h-3.5 w-3.5 shrink-0" />}
            <span className="truncate flex-1">{item.name}</span>
            <span className="text-[10px] bg-muted px-1.5 rounded-full tabular-nums">{item.item.length}</span>
          </button>
          {open && item.item.map((child: any, i: number) => renderItem(child, `${path}/${i}`, depth + 1))}
        </div>
      );
    }
    return null;
  };

  return (
    <div className="flex h-[calc(100vh-230px)] rounded-xl border border-border overflow-hidden shadow-sm">

      {/* ── Sidebar ─────────────────────────────────────────────────────── */}
      <aside className="w-[268px] shrink-0 flex flex-col border-r border-border bg-muted/20">

        {/* Collection header */}
        <div className="px-4 pt-4 pb-3 border-b border-border">
          <div className="flex items-start gap-2">
            <div className="flex-1 min-w-0">
              <p className="text-[9px] font-semibold text-muted-foreground/50 uppercase tracking-[0.15em] mb-1">
                API Collection
              </p>
              <h2 className="text-[13px] font-semibold text-foreground leading-snug">
                {collection.info?.name}
              </h2>
            </div>
          </div>
          {collection.auth && (
            <div className="mt-2.5 inline-flex items-center gap-1.5 text-[11px] text-muted-foreground bg-amber-500/5 border border-amber-500/15 rounded-md px-2 py-1">
              <Lock className="h-3 w-3 text-amber-500 shrink-0" />
              {apiKeyLabel} Auth
            </div>
          )}
        </div>

        {/* Nav tree */}
        <nav className="flex-1 overflow-y-auto py-2 px-2 space-y-px">
          {collectionItems.map((item: any, i: number) => renderItem(item, String(i), 0))}
        </nav>

        {/* Footer */}
        <div className="border-t border-border px-4 py-2.5">
          <button
            onClick={() => setRawMode(v => !v)}
            className="flex items-center gap-1.5 text-[11px] text-muted-foreground hover:text-foreground transition-colors"
          >
            <Terminal className="h-3 w-3" />
            {rawMode ? 'Back to browse' : 'View raw JSON'}
          </button>
        </div>
      </aside>

      {/* ── Main area ───────────────────────────────────────────────────── */}
      <div className="flex-1 flex flex-col min-w-0 bg-card">
        {rawMode ? (
          <div className="flex-1 overflow-auto p-6">
            <pre className="text-xs font-mono text-foreground/60 leading-relaxed">
              {JSON.stringify(collection, null, 2)}
            </pre>
          </div>
        ) : selectedRequest && flattenedRequests.includes(selectedRequest) ? (
          <>
          {renderDefinition && (
            <div role="tablist" aria-label="Endpoint workspace" className="flex shrink-0 border-b border-border px-5">
              {(['request', 'schema', 'function'] as const).map(tab => (
                <button type="button" role="tab" key={tab} aria-selected={endpointTab === tab}
                  onClick={() => setEndpointTab(tab)}
                  className={`px-4 py-3 text-sm border-b-2 ${endpointTab === tab ? 'border-orange-500' : 'border-transparent'}`}>
                  {tab === 'request' ? 'Request' : tab === 'schema' ? 'Schema' : 'Database Function'}
                </button>
              ))}
            </div>
          )}
          <div role="tabpanel" aria-label="Request" className={endpointTab === 'request' ? 'flex-1 min-h-0' : 'hidden'}>
          <RequestPanel
            key={flattenedRequests.indexOf(selectedRequest)}
            request={selectedRequest}
            renderResults={renderResults}

            baseUrl={baseUrl}
            setBaseUrl={setBaseUrl}
            apiKey={apiKey}
            setApiKey={setApiKey}
            apiKeyLabel={apiKeyLabel}
          />
          </div>
          {renderDefinition && endpointTab !== 'request' && (
            <div role="tabpanel" aria-label={endpointTab === 'schema' ? 'Schema' : 'Database Function'} className="flex-1 min-h-0 overflow-auto">
              {renderDefinition(selectedRequest, endpointTab)}
            </div>
          )}
          </>
        ) : (
          /* Empty state */
          <div className="flex-1 flex flex-col items-center justify-center gap-4 text-center p-10">
            <div className="w-14 h-14 rounded-2xl bg-muted/60 flex items-center justify-center border border-border">
              <Globe className="h-6 w-6 text-muted-foreground/30" />
            </div>
            <div>
              <p className="text-sm font-semibold text-foreground">{controlledRequest === null ? 'Endpoint request unavailable' : 'Select an endpoint'}</p>
              <p className="text-xs text-muted-foreground mt-1 max-w-[260px] leading-relaxed">
                {controlledRequest === null
                  ? 'The selected endpoint could not be matched to this generated collection.'
                  : 'Pick a request from the sidebar to view its documentation and try it live.'}
              </p>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}

// ── Request panel (two-column docs + playground) ──────────────────────────────
function RequestPanel({
  request, baseUrl, setBaseUrl, apiKey, setApiKey,
  apiKeyLabel,
  renderResults,
}: {
  request: any;

  baseUrl: string;
  setBaseUrl: (v: string) => void;
  apiKey: string;
  setApiKey: (v: string) => void;
  apiKeyLabel: string;
  renderResults?: PostmanViewerProps['renderResults'];
}) {
  const method  = request.request?.method || 'GET';
  const ms      = mStyle(method);
  const urlObj  = request.request?.url;
  const templateUrl = (typeof urlObj === 'string' ? urlObj : urlObj?.raw || '').replace(/\{\{baseUrl\}\}/g, baseUrl);
  const [queryParameters, setQueryParameters] = useState(() =>
    readFoundryQueryParameters(typeof urlObj === 'object' ? urlObj?.query : undefined)
  );
  const rawUrl = buildFoundryRequestUrl(templateUrl, queryParameters);
  const headers = (request.request?.header || []).filter((h: any) => !h.disabled);
  const body    = request.request?.body;
  const responseExamples = Array.isArray(request.response) ? request.response : [];
  const primaryResponseExample = responseExamples[0] ?? null;

  const description = useMemo(() => {
    const src = request.request?.description;
    const txt = typeof src === 'string' ? src : (src?.content ?? '');
    const trimmed = txt.trim();
    return (!trimmed || trimmed.startsWith('CREATE ') || trimmed.startsWith('--')) ? null : trimmed;
  }, [request]);

  const templateBody = useMemo(() => {
    return request.request?.body?.raw ?? '';
  }, [request]);

  const [editBody, setEditBody]       = useState(templateBody);
  const [response,  setResponse]      = useState<FoundryBrowserResponse | null>(null);
  const [isSending, setIsSending]     = useState(false);
  const [sendError, setSendError]     = useState<string | null>(null);
  const [respTab,   setRespTab]       = useState<'formatted' | 'raw'>('formatted');
  const requestVersion = useRef(0);
  const [sent, setSent] = useState<FoundrySentRequest | null>(null);
  const responseSchemaValue = useMemo(
    () => parseJsonValue(primaryResponseExample?.body) ?? parseJsonValue(response?.body),
    [primaryResponseExample?.body, response?.body]
  );

  // Reset playground state when the selected endpoint changes
  // (BodyEditor resets its own internal state via its own useEffect on templateBody)
  useEffect(() => {
    requestVersion.current += 1;
    setEditBody(templateBody);
    setQueryParameters(readFoundryQueryParameters(typeof urlObj === 'object' ? urlObj?.query : undefined));
    setResponse(null);
    setSent(null);
    setSendError(null);
    setRespTab('formatted');
    setIsSending(false);
    return () => { requestVersion.current += 1; };
  }, [request, templateBody, urlObj]);

  const handleSend = async () => {
    const version = requestVersion.current;
    setIsSending(true);
    setSendError(null);
    setResponse(null);
    setSent(null);
    try {
      const sentRequest = {
        url: templateUrl, method, queryParameters, headers, apiKey, body: editBody,
      };
      const result = await sendFoundryRequest(sentRequest);
      if (requestVersion.current === version) {
        setResponse(result);
        setSent({ request: sentRequest, response: result });
      }
    } catch (err: any) {
      if (requestVersion.current === version) setSendError(err?.message ?? 'Network error');
    }
    if (requestVersion.current === version) setIsSending(false);
  };

  const canBody = method !== 'GET' && method !== 'HEAD';

  return (
    <div className="flex flex-col h-full overflow-hidden">

      {/* ── Endpoint header ─────────────────────────────────────────────── */}
      <div className="flex-none px-7 pt-6 pb-5 border-b border-border">
        <div className="flex items-center gap-3 mb-3.5">
          <span className={`text-[10px] font-bold tracking-wider px-2.5 py-[5px] rounded-md uppercase shrink-0 ${ms.pill}`}>
            {method}
          </span>
          <h1 className="text-[18px] font-semibold text-foreground leading-tight truncate">
            {request.name}
          </h1>
        </div>

        {/* URL bar */}
        <div className="flex items-stretch overflow-hidden rounded-lg border border-border bg-muted/40 font-mono text-xs">
          <span className={`flex items-center shrink-0 px-3 border-r border-border/60 font-bold ${ms.text}`}>
            {method}
          </span>
          <span className="flex-1 min-w-0 px-3 py-2.5 text-foreground/70 truncate">
            {rawUrl}
          </span>
          <CopyBtn
            text={rawUrl}
            className="shrink-0 px-3 text-muted-foreground hover:text-foreground border-l border-border/60"
          />
        </div>

        {description && <DescriptionMeta raw={description} />}
      </div>

      {/* ── Two-column body ──────────────────────────────────────────────── */}
      <div className="flex flex-1 min-h-0 overflow-hidden">

        {/* Left: reference documentation */}
        <div className="flex-1 overflow-y-auto px-7 py-6 space-y-7 border-r border-border">
          {sent && renderResults?.(request, sent, setResponse)}

          {/* Request headers table */}
          {headers.length > 0 && (
            <section>
              <SectionLabel>Request Headers</SectionLabel>
              <div className="rounded-lg border border-border overflow-hidden">
                <table className="w-full text-xs">
                  <thead className="bg-muted/40">
                    <tr>
                      <th className="text-left px-4 py-2.5 font-semibold text-muted-foreground/70 w-2/5 border-b border-border">
                        Name
                      </th>
                      <th className="text-left px-4 py-2.5 font-semibold text-muted-foreground/70 border-b border-border">
                        Value
                      </th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-border">
                    {headers.map((h: any, i: number) => (
                      <tr key={i} className="hover:bg-muted/20 transition-colors">
                        <td className="px-4 py-2.5 font-mono font-medium text-foreground">{h.key}</td>
                        <td className="px-4 py-2.5 font-mono text-muted-foreground">{h.value}</td>
                      </tr>
                    ))}
                    {apiKey && (
                      <tr className="hover:bg-muted/20">
                        <td className="px-4 py-2.5 font-mono font-medium text-foreground">x-api-key</td>
                        <td className="px-4 py-2.5 font-mono text-muted-foreground">••••••••</td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>
            </section>
          )}

          {/* Body schema / example */}
          {body?.raw ? (
            <section>
              <SectionLabel>Request Body</SectionLabel>
              <p className="text-xs text-muted-foreground mb-2.5">
                Content-Type: <span className="font-mono">application/json</span>
              </p>
              <CodeBlock title="Example payload" copyText={templateBody}>
                <SyntaxJson value={templateBody} />
              </CodeBlock>
            </section>
          ) : (method === 'GET' || method === 'HEAD') ? (
            <div className="rounded-lg border border-border bg-muted/20 px-5 py-4">
              <p className="text-xs text-muted-foreground">
                <span className={`font-semibold ${ms.text}`}>{method}</span> requests do not carry a body.
              </p>
            </div>
          ) : null}

          <section>
            <SectionLabel>Response Shape</SectionLabel>
            {Boolean(responseSchemaValue) && (
              <div className="mb-4 space-y-4">
                <ResponseSummary value={responseSchemaValue} />
                <ResponseShapeTable value={responseSchemaValue} />
              </div>
            )}
            {primaryResponseExample?.body ? (
              <>
                <p className="text-xs text-muted-foreground mb-2.5">
                  Example response
                  {primaryResponseExample.code ? (
                    <span className="ml-1 font-mono">({primaryResponseExample.code})</span>
                  ) : null}
                </p>
                <CodeBlock
                  title="Example response"
                  copyText={primaryResponseExample.body}
                >
                  <SyntaxJson value={primaryResponseExample.body} />
                </CodeBlock>
              </>
            ) : response ? (
              <>
                <p className="text-xs text-muted-foreground mb-2.5">
                  Last live response
                  <span className="ml-1 font-mono">({response.status})</span>
                </p>
                <CodeBlock title="Live response" copyText={response.body || '(empty)'}>
                  <SyntaxJson value={response.body || '{}'} />
                </CodeBlock>
              </>
            ) : (
              <div className="rounded-lg border border-border bg-muted/20 px-5 py-4">
                <p className="text-xs text-muted-foreground">
                  No saved response example is available for this endpoint yet. Send a live request to inspect the actual response body.
                </p>
              </div>
            )}
          </section>
        </div>

        {/* Right: interactive playground */}
        <div className="w-[340px] shrink-0 flex flex-col border-l border-border bg-muted/10 overflow-y-auto">

          {/* Config */}
          <div className="px-5 pt-5 pb-4 border-b border-border space-y-3">
            <p className="text-[9.5px] font-semibold text-muted-foreground/60 uppercase tracking-[0.15em]">
              Try it out
            </p>

            <label className="block">
              <span className="flex items-center gap-1.5 text-[11px] font-medium text-muted-foreground mb-1.5">
                <Globe className="h-3 w-3" /> Base URL
              </span>
              <input
                type="text"
                value={baseUrl}
                onChange={e => setBaseUrl(e.target.value)}
                placeholder="https://localhost:8443"
                className="w-full font-mono text-xs bg-card border border-border rounded-lg px-3 py-2 text-foreground placeholder:text-muted-foreground/40 focus:outline-none focus:ring-2 focus:ring-[#FF9935]/30 focus:border-[#FF9935] transition-colors"
              />
            </label>

            <label className="block">
              <span className="flex items-center gap-1.5 text-[11px] font-medium text-muted-foreground mb-1.5">
                <Lock className="h-3 w-3" /> {apiKeyLabel}
              </span>
              <input
                type="password"
                value={apiKey}
                onChange={e => setApiKey(e.target.value)}
                placeholder={`Optional ${apiKeyLabel.toLowerCase()}`}
                className="w-full font-mono text-xs bg-card border border-border rounded-lg px-3 py-2 text-foreground placeholder:text-muted-foreground/40 focus:outline-none focus:ring-2 focus:ring-[#FF9935]/30 focus:border-[#FF9935] transition-colors"
              />
            </label>
          </div>

          {/* Body editor: form inputs or raw JSON */}
          {queryParameters.length > 0 && (
            <fieldset className="px-5 py-4 space-y-3 border-b border-border">
              <legend className="text-xs font-semibold">Query parameters</legend>
              {queryParameters.map((parameter, index) => (
                <div key={`${parameter.key}-${index}`} className="space-y-1">
                  <label className="flex items-center gap-2 text-xs">
                    <input
                      type="checkbox"
                      checked={!parameter.disabled}
                      aria-label={`Include ${parameter.key}`}
                      onChange={event => setQueryParameters(current => current.map((field, position) =>
                        position === index ? { ...field, disabled: !event.target.checked } : field))}
                    />
                    {parameter.key}
                  </label>
                  <input
                    type="text"
                    aria-label={`Value for ${parameter.key}`}
                    value={parameter.value}
                    disabled={parameter.disabled}
                    onChange={event => setQueryParameters(current => current.map((field, position) =>
                      position === index ? { ...field, value: event.target.value } : field))}
                    className="w-full font-mono text-xs bg-card border border-border rounded px-2 py-1.5 disabled:opacity-50"
                  />
                </div>
              ))}
            </fieldset>
          )}

          {canBody && (
            <BodyEditor templateBody={templateBody} onBodyChange={setEditBody} />
          )}

          {/* Send button */}
          <div className="px-5 py-4">
            <button
              onClick={handleSend}
              disabled={isSending}
              className="w-full flex items-center justify-center gap-2 py-2.5 text-sm font-semibold text-white bg-[#FF9935] hover:bg-[#e8882e] active:bg-[#d07928] disabled:opacity-50 rounded-lg transition-colors shadow-sm"
            >
              {isSending
                ? <><Loader2 className="h-4 w-4 animate-spin" /> Sending...</>
                : <><Play className="h-4 w-4" /> Send Request</>}
            </button>
          </div>

          {/* Error */}
          {sendError && (
            <div className="mx-5 mb-4 rounded-lg bg-red-500/10 border border-red-500/20 p-3.5">
              <p className="text-xs font-semibold text-red-500 mb-1">Request failed</p>
              <p className="text-xs text-red-400 font-mono break-all">{sendError}</p>
            </div>
          )}

          {/* Response */}
          {response && (
            <div className="mx-5 mb-6 rounded-lg overflow-hidden border border-border shadow-sm">
              <div className="px-4 py-2 text-xs font-mono break-all border-b border-border" aria-label="Sent request URL">
                {response.url}
              </div>
              {/* Status bar */}
              <div className="flex items-center gap-3 px-4 py-2.5 bg-muted/40 border-b border-border">
                <span className={`text-[10px] font-bold px-2 py-0.5 rounded-md ${statusStyle(response.status)}`}>
                  {response.status} {response.statusText}
                </span>
                <span className="text-[10px] text-muted-foreground">{response.ms} ms</span>
                <CopyBtn text={response.body} className="ml-auto text-muted-foreground hover:text-foreground" />
              </div>
              {/* Tabs */}
              <div className="flex bg-muted/20 border-b border-border">
                {(['formatted', 'raw'] as const).map(tab => (
                  <button
                    key={tab}
                    onClick={() => setRespTab(tab)}
                    className={`px-3.5 py-1.5 text-[10px] font-semibold uppercase tracking-wide border-b-2 transition-colors capitalize ${
                      respTab === tab
                        ? 'text-[#FF9935] border-[#FF9935]'
                        : 'text-muted-foreground border-transparent hover:text-foreground'
                    }`}
                  >
                    {tab}
                  </button>
                ))}
              </div>
              {/* Body */}
              <div className="bg-[#0d1117] p-4 max-h-72 overflow-auto">
                {respTab === 'formatted'
                  ? <SyntaxJson value={response.body || '(empty)'} />
                  : <pre className="text-xs font-mono text-slate-300 leading-relaxed whitespace-pre-wrap">{response.body || '(empty)'}</pre>
                }
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

export default PostmanViewer;
