import type { Resource } from '../models/everyarrow/Resource';
import { isDittoeWizardResource, resourceSelectionKey } from './wizardDraft';

export const serverResourceDetailRefreshKey = (resources: Resource[]) =>
  JSON.stringify(
    resources.map((resource) => ({
      key: resourceSelectionKey(resource),
      mode: isDittoeWizardResource(resource)
        ? resource.dittoe.fieldSelection.mode
        : 'LEGACY',
      fields: resource.fields.map((field) => field.name),
    }))
  );
