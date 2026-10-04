import { useEffect, useState, type ReactNode } from 'react';
import { getOptionalRuntimeConfig } from '../config/runtimeConfig';
import { getRegistrationStatus } from './registrationClient';

export default function InstallationStatusGate({ children }: { children: ReactNode }) {
  const required = getOptionalRuntimeConfig('VITE_REGISTRATION_REQUIRED') === 'true';
  const path = getOptionalRuntimeConfig('VITE_REGISTRATION_PATH') || '/ea-registration';
  const [registered, setRegistered] = useState(false);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(required);

  useEffect(() => {
    if (!required) return;
    const controller = new AbortController();
    getRegistrationStatus(path, controller.signal)
      .then(status => setRegistered(status.registered === true))
      .catch(() => {
        if (!controller.signal.aborted) setError('Unable to verify installation activation.');
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [required, path]);

  if (!required || registered) return <>{children}</>;
  return (
    <main className="min-h-screen bg-white text-slate-900 p-8" role="status">
      <h1 className="text-2xl font-semibold">{loading ? 'Checking installation activation' : 'Installation activation required'}</h1>
      <p className="mt-4">{error || 'This Console requires an activated installation. The previous activation form has been retired; replacement setup is not yet available.'}</p>
      {!loading && <button className="mt-4 rounded border px-4 py-2" onClick={() => window.location.reload()}>Check again</button>}
    </main>
  );
}
