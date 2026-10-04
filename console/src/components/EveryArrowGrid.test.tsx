import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  everyArrowGridEditorFor,
  everyArrowGridDetailToggleText,
  everyArrowGridHeaderFilterFor,
  everyArrowGridSorterFor,
  everyArrowGridTitleFromField,
  normalizeEveryArrowGridRowId,
  prepareEveryArrowGridData,
  shouldEveryArrowGridPaginate,
  type EveryArrowGridColumn,
  type EveryArrowGridRow,
} from './EveryArrowGrid';

const everyArrowGridCss = readFileSync(
  fileURLToPath(new URL('./everyarrow-grid.css', import.meta.url)),
  'utf8'
);

describe('EveryArrowGrid contract translation', () => {
  it('keeps numeric and string row identifiers distinct', () => {
    expect(normalizeEveryArrowGridRowId(42)).toBe('number:42');
    expect(normalizeEveryArrowGridRowId('42')).toBe('string:42');
  });

  it('derives a readable title without requiring renderer metadata', () => {
    expect(everyArrowGridTitleFromField('last_run_at')).toBe('Last Run At');
    expect(everyArrowGridTitleFromField('server-type')).toBe('Server Type');
  });

  it('maps EveryArrow column types to renderer sorting and filtering', () => {
    const booleanColumn: EveryArrowGridColumn<EveryArrowGridRow> = {
      field: 'enabled',
      type: 'boolean',
    };
    const disabledFilterColumn: EveryArrowGridColumn<EveryArrowGridRow> = {
      field: 'details',
      filterable: false,
    };

    expect(everyArrowGridSorterFor('number')).toBe('number');
    expect(everyArrowGridSorterFor('datetime')).toBe('datetime');
    expect(everyArrowGridSorterFor('text')).toBeUndefined();
    expect(everyArrowGridHeaderFilterFor(booleanColumn)).toBe('tickCross');
    expect(everyArrowGridHeaderFilterFor(disabledFilterColumn)).toBe(false);
  });

  it('maps EveryArrow editors without exposing renderer options to screens', () => {
    expect(everyArrowGridEditorFor()).toBe(false);
    expect(everyArrowGridEditorFor('text')).toBe('input');
    expect(everyArrowGridEditorFor('boolean')).toBe('tickCross');
    expect(
      everyArrowGridEditorFor({ type: 'select', values: ['Dev', 'Prod'] })
    ).toBe('list');
  });

  it('describes detail drill-down state explicitly', () => {
    expect(everyArrowGridDetailToggleText(false, 'columns')).toBe(
      'Show columns'
    );
    expect(everyArrowGridDetailToggleText(true, 'columns')).toBe(
      'Hide columns'
    );
  });

  it('keeps shared grid selection checkboxes light in every grid context', () => {
    expect(everyArrowGridCss).toContain(
      ".everyarrow-grid input[type='checkbox']"
    );
    expect(everyArrowGridCss).toContain('background-color: white');
    expect(everyArrowGridCss).toContain('color-scheme: light');
  });

  it('hides local pagination when every row fits on the first page', () => {
    const pagination = { pageSize: 10, pageSizes: [5, 10, 20] };

    expect(shouldEveryArrowGridPaginate(3, pagination)).toBe(false);
    expect(shouldEveryArrowGridPaginate(10, pagination)).toBe(false);
    expect(shouldEveryArrowGridPaginate(11, pagination)).toBe(true);
    expect(shouldEveryArrowGridPaginate(100, false)).toBe(false);
  });

  it('prepares nested rows without flattening or changing stable identities', () => {
    const rows = [
      {
        id: 'group-1',
        children: [{ id: 'job-1', children: [{ id: 'task-1' }] }],
      },
    ];

    const prepared = prepareEveryArrowGridData(
      rows,
      (row) => row.id,
      'children'
    );

    expect(prepared.rows).toHaveLength(1);
    expect(prepared.rowById.size).toBe(3);
    expect(prepared.rowById.get('string:task-1')).toMatchObject({
      id: 'task-1',
    });
    expect(
      (prepared.rows[0].children as Array<Record<string, unknown>>)[0].children
    ).toHaveLength(1);
  });
});
