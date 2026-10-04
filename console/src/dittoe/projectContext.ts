export const resolveDittoeProjectId = (
  providedProjectId: string | null | undefined,
  activeProjectId: string | null | undefined
) => providedProjectId?.trim() || activeProjectId?.trim() || null;

export const DITTOE_PROJECT_CONTEXT_MESSAGE =
  'DITTOE discovery requires an active project. Open the wizard from a project workspace or select a project first.';
