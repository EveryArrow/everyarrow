import { describe, expect, it, vi } from 'vitest';
import {
  beginServiceDataStoreRetrieval,
  serviceDataStoreColumns,
} from './ServiceDataStoreGrid';
import type { ServiceDataRow, ServiceDataStoreColumn } from './types';

interface TestRow extends ServiceDataRow {
  id: number;
  amount: number;
  enabled: boolean;
}

describe('ServiceDataStoreGrid', () => {
  it('maps EveryArrow metadata into the shared grid contract', () => {
    const metadata: ServiceDataStoreColumn[] = [
      {
        field: 'amount',
        title: 'Amount',
        type: 'money',
        formatter: 'money',
        editor: 'number',
        editable: true,
        align: 'right',
        styleToken: 'numeric',
      },
      {
        field: 'enabled',
        type: 'boolean',
        editor: 'checkbox',
        editable: true,
      },
    ];

    const columns = serviceDataStoreColumns<TestRow>(metadata);

    expect(columns[0]).toMatchObject({
      field: 'amount',
      title: 'Amount',
      type: 'number',
      editor: 'number',
      align: 'right',
      className: 'service-data-store-cell-numeric',
    });
    expect(columns[1]).toMatchObject({
      field: 'enabled',
      type: 'boolean',
      editor: 'boolean',
    });
  });

  it('aborts retrieval and suppresses stale callbacks when its lifecycle ends', async () => {
    let receivedController: AbortController | undefined;
    let rejectRequest: ((reason: Error) => void) | undefined;
    const store = {
      retrieve: vi.fn(
        (_params?: ServiceDataRow, controller?: AbortController) => {
          receivedController = controller;
          return new Promise<TestRow[]>((_resolve, reject) => {
            rejectRequest = reject;
          });
        }
      ),
    };
    const observer = {
      onError: vi.fn(),
      onSettled: vi.fn(),
    };

    const retrieval = beginServiceDataStoreRetrieval(
      store,
      undefined,
      observer
    );
    retrieval.cancel();
    rejectRequest?.(new Error('request aborted'));
    await retrieval.completion;

    expect(receivedController?.signal.aborted).toBe(true);
    expect(observer.onError).not.toHaveBeenCalled();
    expect(observer.onSettled).not.toHaveBeenCalled();
  });
});
