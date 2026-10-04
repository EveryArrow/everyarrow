import { useLocation, useParams } from 'react-router-dom';

export const resolveCurrentPath = (
  pathname: string,
  firstNav?: string
): string => {
  // A project's second route segment is its canonical resource ID, not a
  // Console feature. Keep the project workspace bound to the Projects route.
  if (firstNav?.toLowerCase() === 'projects') {
    return firstNav;
  }

  const segments = pathname.split('/').filter(Boolean);
  return segments.length > 0 ? segments[segments.length - 1] : '/';
};

export const useCurrentPath = (): string => {
  const location = useLocation();
  const { firstNav } = useParams();
  return resolveCurrentPath(location.pathname, firstNav);
};
