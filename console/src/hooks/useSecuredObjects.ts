import { useEffect, useState } from 'react';
import {
  loadSecuredObjects,
  type SecuredObjectsPage,
  type SecuredObjectsQuery,
} from '../services/securedObjects';

export const useSecuredObjects = (
  query: SecuredObjectsQuery,
  revision: number
) => {
  const [savedRevision, setSavedRevision] = useState(0);
  useEffect(() => {
    const refresh = () => setSavedRevision((value) => value + 1);
    window.addEventListener('console-zone-item-saved', refresh);
    return () => window.removeEventListener('console-zone-item-saved', refresh);
  }, []);
  const key = JSON.stringify(query);
  const [result, setResult] = useState<{
    key: string;
    page?: SecuredObjectsPage;
    error?: string;
  }>();
  useEffect(() => {
    const controller = new AbortController();
    let current = true;
    setResult(undefined);
    const request = JSON.parse(key) as SecuredObjectsQuery;
    if (!request.console_id) return () => controller.abort();
    void loadSecuredObjects(request, controller).then(
      (page) => {
        if (current) setResult({ key, page });
      },
      (failure: unknown) => {
        if (current)
          setResult({
            key,
            error:
              failure instanceof Error
                ? failure.message
                : 'Unable to load Security inventory.',
          });
      }
    );
    return () => {
      current = false;
      controller.abort();
    };
  }, [key, revision, savedRevision]);
  return {
    page: result?.key === key ? result.page : undefined,
    error: result?.key === key ? result.error : undefined,
    loading: !!query.console_id && result?.key !== key,
  };
};
