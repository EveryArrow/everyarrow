import { describe, expect, it } from 'vitest';
import { parseExecutionSummaryFromLogs } from './executionSummaryParser';
import { resolveProcessingTimeProvenance } from './ExecutionSummary';

describe('parseExecutionSummaryFromLogs', () => {
  it('parses a runner summary split across log chunks', () => {
    const summary = parseExecutionSummaryFromLogs(
      [
        '[INFO] Execution summary for be34cdec -> rowsRead=19,614, rows',
        'Written=18,774, errorRows=0',
      ],
      28_319,
      0
    );

    expect(summary).toMatchObject({
      rowsRead: 19_614,
      rowsWritten: 18_774,
      errorRowCount: 0,
    });
  });
});

describe('resolveProcessingTimeProvenance', () => {
  it('reports a duration calculated from reported timestamps', () => {
    expect(
      resolveProcessingTimeProvenance(
        undefined,
        '2026-07-29 11:44:03.532846',
        '2026-07-29 11:44:18.584303'
      )
    ).toBe('reported');
  });
});
