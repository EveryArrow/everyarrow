import { getRuntimeConfig } from '../../../../config/runtimeConfig';
import type { FoundryPostmanCollection } from '../../../../hooks/useFoundryConsole';

export function downloadFoundryPostman(source: FoundryPostmanCollection, surfaceName: string) {
  const collection = structuredClone(source);
  const baseUrl = getRuntimeConfig('VITE_BACKEND_SERVICES_URI').replace(/\/+$/, '');
  const variable = collection.variable?.find(variable => variable.key === 'baseUrl');
  if (variable) variable.value = baseUrl;
  const url = URL.createObjectURL(new Blob([JSON.stringify(collection, null, 2)], { type: 'application/json' }));
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = `${surfaceName.toLowerCase().replace(/\s+/g, '-')}-postman.json`;
  anchor.click();
  URL.revokeObjectURL(url);
}
