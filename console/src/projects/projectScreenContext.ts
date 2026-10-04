import {
  isProjectScopedConsolePath,
  normalizeConsoleFeaturePath,
} from '../modules/consoleModules';
import type { ConsoleZoneObjectModel } from '../models/ConsoleZoneObjectModel';

/** Route metadata chooses the feature; its existing contract chooses the scope. */
export function projectScreenContext(item: ConsoleZoneObjectModel | null) {
  const feature = normalizeConsoleFeaturePath(
    item?.component_key_name || item?.embedded_path
  );
  return {
    feature,
    projectScoped: isProjectScopedConsolePath(feature),
    selection: feature === 'projects',
  };
}
