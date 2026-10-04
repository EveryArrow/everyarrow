import type { ImpersonationSession } from './impersonationSession';
import { isImpersonationControl } from './impersonationContract';

let session: ImpersonationSession | null = null;
let generation = 0;
export function installImpersonationTransport(value: ImpersonationSession) {
  session = value;
  const unsubscribe = value.subscribe(() => {
    generation++;
  });
  return () => {
    unsubscribe();
    if (session === value) session = null;
    generation++;
  };
}
export const impersonationRevision = () => generation;
export async function impersonationHeaders(url: string | undefined) {
  if (isImpersonationControl(url)) return {};
  if (!session) throw new Error('The Console session is not ready.');
  return session.headers();
}
export function requireCurrentIdentity(
  revision: number | undefined,
  url: string | undefined
) {
  if (!session && revision === undefined) return;
  if (!isImpersonationControl(url) && revision !== generation)
    throw new Error(
      'Discarded a response from a previous identity or session state.'
    );
}
export function mayPersistPrincipalData() {
  return (
    !session ||
    (session.snapshot().phase === 'ready' &&
      session.snapshot().status?.status === 'none')
  );
}

export function requireReadyIdentity() {
  if (session && session.snapshot().phase !== 'ready')
    throw new Error('Access is paused while the Console identity is changing.');
}

export const mayUseRealtime = () =>
  !session ||
  (session.snapshot().phase === 'ready' &&
    session.snapshot().status?.status === 'none');

export function principalDraftStorage(
  storage: Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>
) {
  return {
    getItem: (key: string) => storage.getItem(key),
    setItem: (key: string, value: string) => {
      if (mayPersistPrincipalData()) storage.setItem(key, value);
    },
    removeItem: (key: string) => storage.removeItem(key),
  };
}
