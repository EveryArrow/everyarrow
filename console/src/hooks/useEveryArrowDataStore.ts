import { useCallback, useEffect, useState } from 'react';
import type { EveryArrowDataStore } from '../data/EveryArrowDataStore';

export interface EveryArrowDataStoreState<T extends object> {
  data: readonly T[];
  loading: boolean;
  error: Error | null;
  reload(): void;
}

export function useEveryArrowDataStore<T extends object>(
  store: EveryArrowDataStore<T>
): EveryArrowDataStoreState<T> {
  const [data, setData] = useState<readonly T[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<Error | null>(null);
  const [revision, setRevision] = useState(0);
  const reload = useCallback(() => setRevision((value) => value + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    let active = true;

    setLoading(true);
    setError(null);

    void store
      .load(controller)
      .then((rows) => {
        if (active) setData(rows);
      })
      .catch((loadError: unknown) => {
        if (active && !controller.signal.aborted) {
          setError(
            loadError instanceof Error
              ? loadError
              : new Error('Unable to load grid data')
          );
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
      controller.abort();
    };
  }, [revision, store]);

  return { data, loading, error, reload };
}
