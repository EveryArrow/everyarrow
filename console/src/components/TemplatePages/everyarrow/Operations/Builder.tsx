import AdminApplications from '../../admin/applications';
import { useCurrentConsoleZoneObjectByPath } from '../../../../hooks/useCurrentConsoleZoneObjectByPath';

export default function Builder() {
  const item = useCurrentConsoleZoneObjectByPath();
  return (
    <section className="flex h-full min-h-0 flex-col p-6 bg-white text-slate-900">
      <h1 className="text-2xl font-semibold">
        {item?.name || 'Console Builder'}
      </h1>
      <p className="my-3">
        Edit existing menu labels, descriptions, icons, and ordering. Adding
        menu items and switching to build mode are coming soon.
      </p>
      <AdminApplications />
    </section>
  );
}
