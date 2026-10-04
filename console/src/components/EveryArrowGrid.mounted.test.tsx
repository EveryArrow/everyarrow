// @vitest-environment jsdom

import { useMemo, useState } from 'react';
import { act } from 'react-dom/test-utils';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { serverResourceDetailRefreshKey } from '../dittoe/detailRefresh';
import {
  applyDittoeFieldSelection,
  resourceSelectionKey,
  type DittoeFieldSelectionMode,
  type DittoeWizardResource,
} from '../dittoe/wizardDraft';
import type { Field } from '../models/everyarrow/Field';
import type { Resource } from '../models/everyarrow/Resource';
import { applyResourceFieldSelection } from '../utils/resourceFieldSelection';
import { EveryArrowGrid, type EveryArrowGridColumn } from './EveryArrowGrid';
import { ResourceFieldSelection } from './ResourceFieldSelection';

vi.mock('tabulator-tables', () => {
  type GridData = Record<string, unknown> & { __everyArrowGridKey: string };
  type GridCell = {
    getField(): string;
    getValue(): unknown;
    getRow(): GridRow;
  };
  type GridColumn = {
    field: string;
    formatter?:
      | string
      | ((
          cell: GridCell,
          formatterParams: unknown,
          onRendered: (callback: () => void) => void
        ) => HTMLElement | string);
  };
  type GridOptions = {
    data?: GridData[];
    columns?: GridColumn[];
    rowFormatter?: (row: GridRow) => void;
  };
  type GridEvent =
    | 'tableBuilt'
    | 'renderComplete'
    | 'rowSelected'
    | 'rowDeselected';

  class GridRow {
    readonly element = document.createElement('div');

    constructor(
      private readonly table: FakeTabulator,
      private data: GridData
    ) {
      this.element.className = 'tabulator-row';
      this.element.dataset.rowKey = data.__everyArrowGridKey;
    }

    getData() {
      return this.data;
    }

    setData(data: GridData) {
      this.data = data;
      this.element.dataset.rowKey = data.__everyArrowGridKey;
    }

    getElement() {
      return this.element;
    }

    normalizeHeight() {}

    reformat() {
      this.table.formatRow(this);
    }
  }

  class FakeTabulator {
    private data: GridData[];
    private readonly rows = new Map<string, GridRow>();
    private readonly selected = new Set<string>();
    private readonly listeners = new Map<GridEvent, Array<() => void>>();

    constructor(
      private readonly host: HTMLElement,
      private readonly options: GridOptions
    ) {
      this.data = options.data ?? [];
      this.renderRows();
      queueMicrotask(() => this.emit('tableBuilt'));
    }

    on(event: GridEvent, callback: () => void) {
      const callbacks = this.listeners.get(event) ?? [];
      callbacks.push(callback);
      this.listeners.set(event, callbacks);
    }

    private emit(event: GridEvent) {
      for (const callback of this.listeners.get(event) ?? []) callback();
    }

    private renderRows() {
      const retainedKeys = new Set<string>();
      for (const data of this.data) {
        const key = data.__everyArrowGridKey;
        retainedKeys.add(key);
        const row = this.rows.get(key) ?? new GridRow(this, data);
        row.setData(data);
        this.rows.set(key, row);
        this.renderCells(row);
        this.formatRow(row);
        if (!row.element.isConnected) this.host.appendChild(row.element);
      }
      for (const [key, row] of this.rows) {
        if (!retainedKeys.has(key)) {
          row.element.remove();
          this.rows.delete(key);
        }
      }
      this.emit('renderComplete');
    }

    private renderCells(row: GridRow) {
      row.element.replaceChildren();
      for (const column of this.options.columns ?? []) {
        const cellElement = document.createElement('div');
        cellElement.className = 'tabulator-cell';
        const cell: GridCell = {
          getField: () => column.field,
          getValue: () => row.getData()[column.field],
          getRow: () => row,
        };
        if (column.formatter === 'rowSelection') {
          const checkbox = document.createElement('input');
          checkbox.type = 'checkbox';
          checkbox.dataset.rowValue = String(
            row.getData().name ?? row.getData().__everyArrowGridKey
          );
          checkbox.checked = this.selected.has(
            row.getData().__everyArrowGridKey
          );
          checkbox.addEventListener('change', () => {
            const key = row.getData().__everyArrowGridKey;
            if (checkbox.checked) {
              this.selected.add(key);
              this.emit('rowSelected');
            } else {
              this.selected.delete(key);
              this.emit('rowDeselected');
            }
          });
          cellElement.appendChild(checkbox);
        } else if (typeof column.formatter === 'function') {
          const renderedCallbacks: Array<() => void> = [];
          const content = column.formatter(cell, undefined, (callback) =>
            renderedCallbacks.push(callback)
          );
          if (typeof content === 'string') cellElement.textContent = content;
          else cellElement.appendChild(content);
          for (const callback of renderedCallbacks) callback();
        } else {
          cellElement.textContent = String(row.getData()[column.field] ?? '');
        }
        row.element.appendChild(cellElement);
      }
    }

    formatRow(row: GridRow) {
      this.options.rowFormatter?.(row);
    }

    replaceData(data: GridData[]) {
      this.data = data;
      this.renderRows();
    }

    getSelectedData() {
      return this.data.filter((row) =>
        this.selected.has(row.__everyArrowGridKey)
      );
    }

    deselectRow() {
      this.selected.clear();
      this.syncCheckboxes();
    }

    selectRow(keys: string[]) {
      for (const key of keys) this.selected.add(key);
      this.syncCheckboxes();
    }

    private syncCheckboxes() {
      for (const [key, row] of this.rows) {
        const checkbox = row.element.querySelector<HTMLInputElement>(
          'input[type="checkbox"]'
        );
        if (checkbox) checkbox.checked = this.selected.has(key);
      }
    }

    getRow(key: string) {
      return this.rows.get(key) ?? false;
    }

    destroy() {}
    redraw() {}
    clearFilter() {}
    setFilter() {}
  }

  return { TabulatorFull: FakeTabulator };
});

const FIELDS = [
  { name: 'OrderID', dataType: 'Integer', isNullable: false },
  { name: 'Name', dataType: 'String', isNullable: true },
] as Field[];

const DITTOE_RESOURCE = {
  resourceID: 41,
  resourceName: 'Orders',
  server: {},
  serverType: 'Database',
  resourceProperties: { schema: 'Sales' },
  fields: [],
  strategy: '',
  dittoe: {
    key: '41|schema=Sales|resource=Orders',
    reference: {
      customer_server_id: 41,
      resource_name: 'Orders',
      identity_properties: { schema: 'Sales' },
    },
    strategyId: 7,
    fieldSelection: { mode: 'ALL', fieldNames: [] },
  },
} as unknown as DittoeWizardResource;

const LEGACY_RESOURCE = {
  resourceID: 73,
  resourceName: 'ModelOrders',
  server: {},
  serverType: 'Database',
  resourceProperties: {},
  fields: [],
  strategy: 'legacy.ModelStrategy',
} as unknown as Resource;

const RESOURCE_COLUMNS: EveryArrowGridColumn<Resource>[] = [
  { field: 'resourceName', title: 'Resource' },
];

function selectionState(resource: Resource | undefined) {
  if (!resource) return 'NONE';
  if ('dittoe' in resource) {
    const selected = resource as DittoeWizardResource;
    return `${selected.dittoe.fieldSelection.mode}:${selected.fields
      .map((field) => field.name)
      .join(',')}`;
  }
  return `LEGACY:${resource.fields.map((field) => field.name).join(',')}`;
}

function ResourceSelectionHarness({ resource }: { resource: Resource }) {
  const isDittoe = 'dittoe' in resource;
  const gridData = useMemo(() => [resource], [resource]);
  const [selectedResources, setSelectedResources] = useState<Resource[]>([
    isDittoe
      ? ({
          ...resource,
          fields: FIELDS,
          dittoe: {
            ...(resource as DittoeWizardResource).dittoe,
            fieldSelection: { mode: 'ALL', fieldNames: [] },
          },
        } as DittoeWizardResource)
      : { ...resource, fields: FIELDS },
  ]);
  const selectedResource = selectedResources[0];
  const updateFields = (fields: Field[], mode: DittoeFieldSelectionMode) => {
    setSelectedResources((previous) =>
      isDittoe
        ? applyDittoeFieldSelection(
            previous,
            resource as DittoeWizardResource,
            fields,
            mode
          )
        : applyResourceFieldSelection(previous, resource, fields)
    );
  };

  return (
    <>
      <output data-testid="selection-state">
        {selectionState(selectedResource)}
      </output>
      <EveryArrowGrid
        ariaLabel={isDittoe ? 'DITTOE resources' : 'Model resources'}
        data={gridData}
        columns={RESOURCE_COLUMNS}
        getRowId={resourceSelectionKey}
        selection="none"
        detailLabel="Fields"
        detailRefreshKey={serverResourceDetailRefreshKey(selectedResources)}
        renderDetail={() => (
          <ResourceFieldSelection
            resource={resource}
            fields={FIELDS}
            selectedResource={selectedResource}
            onSelectionChange={updateFields}
          />
        )}
      />
    </>
  );
}

const click = async (element: HTMLElement) => {
  await act(async () => {
    element.click();
    await Promise.resolve();
  });
};

const required = <T extends Element>(value: T | null, description: string) => {
  if (!value) throw new Error(`Missing ${description}`);
  return value;
};

describe('EveryArrowGrid mounted detail refresh', () => {
  let container: HTMLDivElement;
  let root: Root;

  beforeEach(async () => {
    vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
    if (!window.requestAnimationFrame) {
      vi.stubGlobal('requestAnimationFrame', (callback: FrameRequestCallback) =>
        window.setTimeout(() => callback(performance.now()), 0)
      );
      vi.stubGlobal('cancelAnimationFrame', window.clearTimeout);
    }
    container = document.createElement('div');
    document.body.appendChild(container);
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    container.remove();
    vi.clearAllMocks();
    vi.unstubAllGlobals();
  });

  it('keeps a DITTOE detail open and current through ALL, EXPLICIT, and field changes', async () => {
    await act(async () =>
      root.render(<ResourceSelectionHarness resource={DITTOE_RESOURCE} />)
    );
    const row = required(
      container.querySelector<HTMLElement>('.tabulator-row'),
      'DITTOE resource row'
    );
    const rowKey = row.dataset.rowKey;

    await click(
      required(
        row.querySelector<HTMLButtonElement>('.everyarrow-grid-detail-toggle'),
        'DITTOE detail toggle'
      )
    );
    expect(
      required(
        row.querySelector<HTMLInputElement>('input[type="radio"][value="ALL"]'),
        'ALL field-selection control'
      ).checked
    ).toBe(true);

    await click(
      required(
        row.querySelector<HTMLInputElement>(
          'input[type="radio"][value="EXPLICIT"]'
        ),
        'EXPLICIT field-selection control'
      )
    );
    expect(
      required(
        row.querySelector<HTMLInputElement>(
          'input[type="radio"][value="EXPLICIT"]'
        ),
        'refreshed EXPLICIT field-selection control'
      ).checked
    ).toBe(true);
    expect(
      required(
        row.querySelector<HTMLElement>('[aria-live="polite"]'),
        'refreshed DITTOE field-selection summary'
      ).textContent
    ).toBe('2 fields selected');
    expect(
      required(
        container.querySelector<HTMLOutputElement>(
          '[data-testid="selection-state"]'
        ),
        'DITTOE selection state'
      ).textContent
    ).toBe('EXPLICIT:OrderID,Name');

    await click(
      required(
        row.querySelector<HTMLInputElement>(
          'input[type="checkbox"][data-row-value="Name"]'
        ),
        'Name field selection'
      )
    );
    expect(
      required(
        container.querySelector<HTMLOutputElement>(
          '[data-testid="selection-state"]'
        ),
        'updated DITTOE selection state'
      ).textContent
    ).toBe('EXPLICIT:OrderID');
    expect(
      required(
        row.querySelector<HTMLElement>('[aria-live="polite"]'),
        'updated DITTOE field-selection summary'
      ).textContent
    ).toBe('1 field selected');
    expect(
      required(
        row.querySelector<HTMLInputElement>(
          'input[type="checkbox"][data-row-value="Name"]'
        ),
        'updated Name field selection'
      ).checked
    ).toBe(false);
    expect(row.querySelector('.everyarrow-grid-detail')).not.toBeNull();
    expect(container.querySelector('.tabulator-row')).toBe(row);
    expect(row.dataset.rowKey).toBe(rowKey);
  });

  it('keeps a legacy Models detail open and current through field changes', async () => {
    await act(async () =>
      root.render(<ResourceSelectionHarness resource={LEGACY_RESOURCE} />)
    );
    const row = required(
      container.querySelector<HTMLElement>('.tabulator-row'),
      'legacy Models resource row'
    );
    const rowKey = row.dataset.rowKey;

    await click(
      required(
        row.querySelector<HTMLButtonElement>('.everyarrow-grid-detail-toggle'),
        'legacy Models detail toggle'
      )
    );
    expect(row.querySelector('input[type="radio"]')).toBeNull();
    await click(
      required(
        row.querySelector<HTMLInputElement>(
          'input[type="checkbox"][data-row-value="Name"]'
        ),
        'legacy Name field selection'
      )
    );
    expect(
      required(
        container.querySelector<HTMLOutputElement>(
          '[data-testid="selection-state"]'
        ),
        'updated legacy Models selection state'
      ).textContent
    ).toBe('LEGACY:OrderID');
    expect(
      required(
        row.querySelector<HTMLElement>('[aria-live="polite"]'),
        'updated legacy field-selection summary'
      ).textContent
    ).toBe('1 field selected');
    expect(
      required(
        row.querySelector<HTMLInputElement>(
          'input[type="checkbox"][data-row-value="Name"]'
        ),
        'updated legacy Name field selection'
      ).checked
    ).toBe(false);
    expect(row.querySelector('.everyarrow-grid-detail')).not.toBeNull();
    expect(container.querySelector('.tabulator-row')).toBe(row);
    expect(row.dataset.rowKey).toBe(rowKey);
  });
});
