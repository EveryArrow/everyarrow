import { ZONE_TYPES } from '../../enums/ZoneTypes';
import {
  isNavigationGroup,
  type ConsoleNavigationNode,
} from '../../utils/consoleNavigation';
import MenuItem from '../MenuItem';

export default function NavigationTree({
  nodes,
}: {
  nodes: ConsoleNavigationNode[];
}) {
  return (
    <>
      {nodes.map(({ item, children }) =>
        isNavigationGroup(item) ? (
          <details key={item.id} open className="my-1">
            <summary className="cursor-pointer rounded p-2 text-sm font-semibold text-menu-item hover:bg-menu-item">
              {item.name}
            </summary>
            <div className="ml-3 border-l border-slate-600 pl-2">
              <NavigationTree nodes={children} />
            </div>
          </details>
        ) : (
          <MenuItem
            key={item.id}
            consoleZoneObject={item}
            zoneTypeId={ZONE_TYPES.ZONE_NAV_2}
          />
        )
      )}
    </>
  );
}
