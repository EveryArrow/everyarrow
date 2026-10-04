import { useEffect, useState } from 'react';
import { useLocation } from 'react-router-dom';
import {
  ACTIVE_PROJECT_CHANGED_EVENT,
  activeProjectId,
  projectIdFromSearch,
} from './activeProject';

export const useActiveProjectId = () => {
  const { search } = useLocation();
  const [projectId, setProjectId] = useState<string | null>(() =>
    activeProjectId()
  );

  useEffect(() => {
    const refresh = () => setProjectId(activeProjectId(search));
    refresh();
    window.addEventListener(ACTIVE_PROJECT_CHANGED_EVENT, refresh);
    window.addEventListener('popstate', refresh);
    return () => {
      window.removeEventListener(ACTIVE_PROJECT_CHANGED_EVENT, refresh);
      window.removeEventListener('popstate', refresh);
    };
  }, [search]);

  return projectIdFromSearch(search) ?? projectId;
};
