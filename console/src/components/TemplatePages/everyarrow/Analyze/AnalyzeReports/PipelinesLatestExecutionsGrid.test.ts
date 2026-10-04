import { describe, expect, it } from 'vitest';
import { isValidElement } from 'react';
import {
  formatExecutionTimestamp,
  flattenLatestExecutions,
  latestExecutionsGridConfig,
  OPERATIONS_ROOT_PAGE_SIZE,
  operationsHierarchyChildGridParams,
  operationsHierarchyGridParams,
  parseOperationsHierarchyResponse,
  perchUnitTypeLabel,
  pruneLatestExecutionsToFailures,
  transformLatestExecutions,
} from './PipelinesLatestExecutionsGrid';

describe('PipelinesLatestExecutionsGrid layout', () => {
  it('opts into internal horizontal scrolling', () => {
    expect(latestExecutionsGridConfig.responsive).toBe('scroll');
    expect(latestExecutionsGridConfig.pagination).toBe(false);
    expect(latestExecutionsGridConfig).not.toHaveProperty('height');
  });

  it('keeps readable identity columns fixed on the left', () => {
    const identityColumns = latestExecutionsGridConfig.columns.slice(0, 4);

    expect(identityColumns.map((column) => column.field)).toEqual([
      'operation',
      'application',
      'system',
      'type',
    ]);
    expect(
      identityColumns.every(
        (column) =>
          column.frozen === true &&
          column.sortable === true &&
          column.filterable === true &&
          typeof column.minWidth === 'number' &&
          column.minWidth >= 110
      )
    ).toBe(true);
  });

  it('requests only ten root nodes for each operations page', () => {
    expect(OPERATIONS_ROOT_PAGE_SIZE).toBe(10);
  });

  it('gives every run column enough width to force grid-local overflow', () => {
    const executionColumns = latestExecutionsGridConfig.columns.slice(4);

    expect(executionColumns).toHaveLength(10);
    expect(executionColumns[0].sortable).toBe(true);
    expect(executionColumns.slice(1).every((column) => column.sortable === false)).toBe(
      true
    );
    expect(
      executionColumns.every(
        (column) =>
          column.align === 'center' &&
          typeof column.minWidth === 'number' &&
          column.minWidth >= 132
      )
    ).toBe(true);
  });

  it('passes the stable execution record to the status detail control', () => {
    const execution = {
      execution_number: 1,
      execution_id: 'execution-1',
      successful: false,
      exception: 'boom',
      start_at: '2026-08-18T10:00:00.000Z',
      end_at: '2026-08-18T10:00:01.000Z',
      runtime_environment: 'local',
      statistics: { calls: 1 },
      messages: [{ level: 'ERROR', message: 'failure detail' }],
      details: { message: 'failed safely' },
    };
    const [row] = transformLatestExecutions([
      {
        unit_id: 'job-1',
        parent_unit_id: null,
        unit_type: 'job',
        name: 'Demo',
        application: 'EveryArrow',
        system: 'Event Manager',
        executions: [execution],
        children: [],
      },
    ]);
    const statusColumn = latestExecutionsGridConfig.columns[4];
    const element = statusColumn.renderCell?.(row, row.last_run);

    expect(isValidElement(element)).toBe(true);
    if (!isValidElement<{ execution_id: string }>(element)) return;
    expect(element.props).toMatchObject(execution);
  });

  it('preserves the backend-authored hierarchy and stable unit identifiers', () => {
    const [group] = transformLatestExecutions([
      {
        unit_id: 'group-1',
        parent_unit_id: null,
        unit_type: 'job_group',
        name: 'Load AdventureWorks',
        application: 'DITTOE',
        system: 'EveryArrow',
        executions: [],
        children: [
          {
            unit_id: 'job-1',
            parent_unit_id: 'group-1',
            unit_type: 'job',
            name: 'Load customers',
            application: 'DITTOE',
            system: 'EveryArrow',
            executions: [],
            children: [
              {
                unit_id: 'task-1',
                parent_unit_id: 'job-1',
                unit_type: 'task',
                name: 'Read source rows',
                application: 'DITTOE',
                system: 'EveryArrow',
                executions: [],
              },
            ],
          },
        ],
      },
    ]);

    expect(group).toMatchObject({
      unit_id: 'group-1',
      parent_unit_id: null,
      type: 'Job Group',
      operation: 'Load AdventureWorks',
    });
    expect(group.children[0]).toMatchObject({
      unit_id: 'job-1',
      parent_unit_id: 'group-1',
      type: 'Job',
    });
    expect(group.children[0].children[0]).toMatchObject({
      unit_id: 'task-1',
      parent_unit_id: 'job-1',
      type: 'Task',
    });
  });

  it('shows expansion only for unresolved nodes the backend marks as parents', () => {
    const [parent, leaf] = transformLatestExecutions([
      {
        unit_id: 'parent-1',
        unit_type: 'job_group',
        name: 'Parent',
        application: null,
        system: null,
        has_children: true,
        executions: [],
      },
      {
        unit_id: 'leaf-1',
        unit_type: 'task',
        name: 'Leaf',
        application: null,
        system: null,
        has_children: false,
        executions: [],
      },
    ]);

    expect(parent.hasChildren).toBe(true);
    expect(parent.children).toEqual([]);
    expect(leaf.hasChildren).toBe(false);
    expect(leaf.children).toEqual([]);
  });

  it('never advertises Task children even when stale metadata says it has them', () => {
    const [task] = transformLatestExecutions([
      {
        unit_id: 'task-1',
        unit_type: 'task',
        name: 'Terminal task',
        application: null,
        system: null,
        has_children: true,
        executions: [],
      },
    ]);

    expect(task.type).toBe('Task');
    expect(task.hasChildren).toBe(false);
  });

  it('flattens only children of explicitly expanded parents', () => {
    const rows = transformLatestExecutions([
      {
        unit_id: 'group-1',
        unit_type: 'job_group',
        name: 'Group',
        application: null,
        system: null,
        has_children: true,
        executions: [],
        children: [
          {
            unit_id: 'job-1',
            parent_unit_id: 'group-1',
            unit_type: 'job',
            name: 'Job',
            application: null,
        system: null,
        has_children: false,
            executions: [],
          },
        ],
      },
    ]);

    expect(
      flattenLatestExecutions(rows, new Set(), new Set(), new Set()).map(
        (row) => row.unit_id
      )
    ).toEqual(['group-1']);
    expect(
      flattenLatestExecutions(
        rows,
        new Set(['group-1']),
        new Set(),
        new Set()
      ).map((row) => row.unit_id)
    ).toEqual(['group-1', 'job-1']);
  });

  it('maps grid sorting and filters to the server hierarchy contract', () => {
    expect(
      operationsHierarchyGridParams(
        [{ field: 'operation', direction: 'desc' }],
        [
          { field: 'application', operator: 'contains', value: 'DITTOE' },
          { field: 'type', operator: 'equals', value: 'Job Group' },
        ],
        ' Job Group '
      )
    ).toEqual({
      sort_field: 'name',
      sort_direction: 'desc',
      application_name: 'DITTOE',
      unit_type: 'job_group',
      search: 'Job Group',
    });
  });

  it('omits empty hierarchy search text from the server request', () => {
    expect(operationsHierarchyGridParams([], [], '   ')).toEqual({});
  });

  it('maps the latest run column to the server sort contract', () => {
    expect(
      operationsHierarchyGridParams(
        [{ field: 'last_run', direction: 'desc' }],
        []
      )
    ).toEqual({
      sort_field: 'latest_run_at',
      sort_direction: 'desc',
    });
  });

  it('does not apply a parent-level column filter to a lazy child request', () => {
    expect(
      operationsHierarchyChildGridParams({
        sort_field: 'latest_run_at',
        sort_direction: 'desc',
        unit_type: 'job_group',
        application_name: 'DITTOE',
      })
    ).toEqual({
      sort_field: 'latest_run_at',
      sort_direction: 'desc',
    });
  });

  it('keeps only failure branches without rolling child status onto ancestors', () => {
    const execution = (execution_id: string, successful: boolean) => ({
      execution_number: 1,
      execution_id,
      successful,
      start_at: '2026-08-18T10:00:00.000Z',
    });
    const rows = transformLatestExecutions([
      {
        unit_id: 'group-1',
        unit_type: 'job_group',
        name: 'Group',
        application: 'DITTOE',
        system: 'EveryArrow',
        executions: [execution('group-success', true)],
        children: [
          {
            unit_id: 'job-failed',
            parent_unit_id: 'group-1',
            unit_type: 'job',
            name: 'Failed job',
            application: 'DITTOE',
            system: 'EveryArrow',
            executions: [execution('job-failure', false)],
          },
          {
            unit_id: 'job-success',
            parent_unit_id: 'group-1',
            unit_type: 'job',
            name: 'Successful sibling',
            application: 'DITTOE',
            system: 'EveryArrow',
            executions: [execution('job-success', true)],
          },
        ],
      },
    ]);

    const failures = pruneLatestExecutionsToFailures(rows);

    expect(failures).toHaveLength(1);
    expect(failures[0].last_run).toMatchObject({
      execution_id: 'group-success',
      successful: true,
    });
    expect(failures[0].children.map((row) => row.unit_id)).toEqual([
      'job-failed',
    ]);
  });

  it('formats the local date and time as two compact values without a comma', () => {
    const timestamp = formatExecutionTimestamp(
      new Date(2026, 7, 30, 17, 41, 12, 340)
    );

    expect(timestamp.date).toBe('8/30/26');
    expect(timestamp.time).toContain('5:41:12.34');
    expect(`${timestamp.date}${timestamp.time}`).not.toContain(',');
  });

  it('preserves the hierarchy envelope while unwrapping transport data', () => {
    const response = parseOperationsHierarchyResponse({
      data: JSON.stringify({
        data: [
          {
            unit_id: 'group-1',
            parent_unit_id: null,
            unit_type: 'JOB_GROUP',
            name: 'Group',
            application: 'DITTOE',
            system: 'EveryArrow',
            has_children: true,
            executions: [],
          },
        ],
        parent_unit_id: null,
        pagination: {
          page: 1,
          page_size: 50,
          total_items: 1,
          total_pages: 1,
          has_previous: false,
          has_next: false,
        },
      }),
    });

    expect(response.data[0]).toMatchObject({
      unit_id: 'group-1',
      has_children: true,
    });
    expect(response.pagination.total_items).toBe(1);
  });

  it('rejects malformed nodes without crashing the type label formatter', () => {
    expect(perchUnitTypeLabel(undefined)).toBe('Unknown');
    expect(() =>
      parseOperationsHierarchyResponse({
        data: [],
        parent_unit_id: null,
        pagination: {
          page: 1,
          page_size: 50,
          total_items: 0,
          total_pages: 0,
          has_previous: false,
          has_next: false,
        },
      })
    ).not.toThrow();
  });
});
