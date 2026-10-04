import { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';
import { useSearchParams } from 'react-router-dom';
import { getIcon } from '../../utils';

interface ToolbarItemProps {
  toolbarItem: ConsoleZoneObjectModel;
}

/**
 * The button updates the "view" search parameter in the URL to match the `signal` of the toolbar item.
 * It also visually highlights the button if the current "view" matches the toolbar item's signal.
 */
const ViewSearchParamsButton = ({ toolbarItem }: ToolbarItemProps) => {
  // Use URL search parameters to get and set the "view" parameter.
  const [searchParams, setSearchParams] = useSearchParams();

  // Determine if the current "view" matches the toolbar item's signal.
  const currentViewSelected = searchParams.get('view') === toolbarItem.signal;

  // Dynamically resolve the Material Design icon component based on the toolbar item's `ui_icon` property.
  const IconComponent = toolbarItem?.ui_icon
    ? getIcon(toolbarItem.ui_icon)
    : getIcon('MdInfo');

  /**
   * Handles the button click event.
   * Updates the "view" search parameter in the URL to the toolbar item's signal.
   */
  const handleOnClick = () => {
    setSearchParams((searchParams) => ({
      ...Object.fromEntries(searchParams),
      view: toolbarItem.signal ?? '',
    }));
  };

  return (
    <button
      type="button"
      className={`toolbar-grid-btn min-w-16 cursor-pointer rounded-lg px-3 py-1 hover:bg-menu-item ${currentViewSelected ? 'bg-menu-item' : ''}`}
      onClick={handleOnClick}
    >
      <div className="flex flex-col items-center ">
        {IconComponent ? (
          <IconComponent className="text-3xl" />
        ) : (
          <span className="material-icons">apps</span>
        )}
        <span className="text-center text-xs">{toolbarItem.name}</span>
      </div>
    </button>
  );
};

export default ViewSearchParamsButton;
