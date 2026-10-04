import { useEffect, useRef } from 'react';

import { emitCustomEvent } from 'react-custom-events';
import { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';
import { getIcon } from '../../utils';

interface GridButtonProps {
  toolbarItem: ConsoleZoneObjectModel;
}

const GridButton = ({ toolbarItem }: GridButtonProps) => {
  const elRef = useRef(null);

  useEffect(() => {
    onLoadWrapper(elRef.current, toolbarItem); // on initiazing
  }, []);

  const IconComponent = toolbarItem?.ui_icon ? getIcon(toolbarItem.ui_icon) : getIcon('MdInfo');

  const onLoadWrapper = (
    e: HTMLButtonElement | null,
    item: ConsoleZoneObjectModel
  ) => {
    // Defer the load signal until the native button has mounted.
    setTimeout(() =>
      emitCustomEvent(`${item.signal}_load`, {
        instance: e,
        item,
      })
    );
  };

  const onActionWrapper = (
    e: HTMLButtonElement | null,
    item: ConsoleZoneObjectModel,
    action: number
  ) => {
    emitCustomEvent(`${item.signal}`, {
      instance: e,
      item,
      action,
    });
  };

  return (
    <button
      className="toolbar-grid-btn cursor-pointer hover:bg-menu-item p-2 rounded-lg"
      onClick={() => onActionWrapper(elRef.current, toolbarItem, 0)}
      data-toolbar-signal={toolbarItem.signal}
      ref={elRef}
    >
      <div className="flex flex-col items-center ">
        <IconComponent className="text-3xl" />
        {toolbarItem.name && (
          <span className="text-center text-xs">{toolbarItem.name}</span>
        )}
      </div>
    </button>
  );
};

export default GridButton;
