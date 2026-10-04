import type { StoreApi } from 'zustand';
import { useAppStore } from '../store/appStore';
import { useConsoleStore } from '../store/consoleStore';
import { useSecurityRolesStore } from '../store/securityRolesStore';
import { useSecurityUsersStore } from '../store/securityUsersStore';
import { useTemplateStore } from '../store/templateStore';
import { usePerchStore } from '../store/perchStore';
import { useNotificationStore } from '../store/notificationStore';
import { useDevModeStore } from '../store/devModeStore';
import { useZoneWizardStore } from '../store/zoneWizardStore';
import { useZoneStore } from '../store/useZoneStore';
import { useOrchestrationStore } from '../store/orchestrationStore';
import { usePipelineStore } from '../components/TemplatePages/everyarrow/Pipelines/pipeline-editor/store';
import { usePipelineAddWizardStore } from '../components/TemplatePages/everyarrow/Pipelines/pipeline-add-wizard/store';
import {
  useAddConnectionStore,
  useEditConnectionStore,
} from '../components/TemplatePages/everyarrow/Connections/store';
import { useGetStartedWithEveryArrowWizardStore } from '../components/TemplatePages/everyarrow/Orchestrations/store';
import { resetConnectionHealth } from '../hooks/useConnectionHealth';
import { clearActiveProject } from '../projects/activeProject';

const reset = <T>(store: StoreApi<T>) =>
  store.setState(store.getInitialState(), true);
/** Called only on initial recovery of delegation or an explicitly approved identity switch. */
export function resetConsoleIdentity(clearSelections: boolean) {
  const consoleId = useConsoleStore.getState().consoleId;
  reset(useConsoleStore);
  useConsoleStore.getState().updateConsoleId(consoleId);
  if (!clearSelections) return;
  resetConnectionHealth();
  reset(useAppStore);
  reset(useSecurityRolesStore);
  reset(useSecurityUsersStore);
  reset(useTemplateStore);
  reset(usePerchStore);
  reset(useNotificationStore);
  reset(useDevModeStore);
  reset(useZoneWizardStore);
  reset(useZoneStore);
  reset(useOrchestrationStore);
  reset(usePipelineStore);
  reset(usePipelineAddWizardStore);
  reset(useAddConnectionStore);
  reset(useEditConnectionStore);
  reset(useGetStartedWithEveryArrowWizardStore);
  clearActiveProject();
  // Existing draft/redirect owners; no session, profile or credential is written to storage.
  localStorage.removeItem('pipeline-metadata-storage');
  localStorage.removeItem('redirect_to');
}
