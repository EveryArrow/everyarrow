import { useToolbarAction, type ToolbarAction as Action } from '../../../../hooks/useToolbarAction';

export function FoundryToolbarBindings({ onNew, onEdit, onDelete, onDownload }: {
  onNew?: Action; onEdit?: Action; onDelete?: Action; onDownload?: Action;
}) {
  useToolbarAction('onFoundrySurfaceNew', onNew);
  useToolbarAction('onFoundrySurfaceEdit', onEdit);
  useToolbarAction('onFoundrySurfaceDelete', onDelete);
  useToolbarAction('onFoundryPostmanDownload', onDownload);
  return null;
}
