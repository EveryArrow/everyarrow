import { useCurrentConsoleZoneObjectByPath } from '../hooks/useCurrentConsoleZoneObjectByPath';

export default function ComingSoon() {
  const item = useCurrentConsoleZoneObjectByPath();
  return (
    <section className="p-6 text-slate-900">
      <h1 className="text-2xl font-semibold">{item?.name}</h1>
      <p className="mt-3 text-slate-600">Coming soon.</p>
    </section>
  );
}
