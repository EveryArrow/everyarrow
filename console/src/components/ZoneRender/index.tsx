import { useMemo, useState } from 'react';
import { Button } from '../everyarrow-controls';
import { ZONE_TYPES } from '../../enums/ZoneTypes';
import { ConsoleZoneModel } from '../../models/ConsoleZoneModel';
import { useAppStore } from '../../store/appStore';
import { useDevModeStore } from '../../store/devModeStore';
import { getZoneFromZoneType } from '../../utils';
import MenuItem from '../MenuItem';
import { useNavigate } from 'react-router-dom';
import { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';
import ZoneWizard from './ZoneWizard';
import { useUserCMDFetched } from '../../store/consoleStore';
import NavigationTree from './NavigationTree';
import {
  buildConsoleNavigation,
  isNavigationGroup,
  isVisibleConsoleItem,
  uniqueConsoleNavigationItems,
} from '../../utils/consoleNavigation';
import {
  compareConsoleNavigationItems,
  isConsoleZoneObjectVisibleInPrimaryNavigation,
} from '../../modules/consoleModules';

interface ZoneRenderProps {
  zoneMetadata: ConsoleZoneModel[] | undefined;
  zoneTypeId: number | string;
}

const ZoneRender = ({ zoneMetadata, zoneTypeId }: ZoneRenderProps) => {
  const userCMDFetched = useUserCMDFetched();
  const navigate = useNavigate();
  const [isWizardOpen, setIsWizardOpen] = useState<boolean>(false);
  const zone = getZoneFromZoneType(zoneMetadata, zoneTypeId);
  const selectedFirstNav = useAppStore((state) => state.selectedFirstNav);
  const updateSelectedFirstNav = useAppStore(
    (state) => state.updateSelectedFirstNav
  );
  const updateSelectedSecondNav = useAppStore(
    (state) => state.updateSelectedSecondNav
  );
  const isBuilder = useDevModeStore((state) => state.isBuilder);

  const visibleItems = useMemo(() => {
    if (zoneTypeId === ZONE_TYPES.ZONE_NAV_1) {
      return uniqueConsoleNavigationItems(
        (zone?.console_zone_objects ?? []).filter((item) => {
          const isVisible = userCMDFetched
            ? true
            : item.is_auth_protected === false;

          return (
            isVisible &&
            isConsoleZoneObjectVisibleInPrimaryNavigation(item) &&
            isVisibleConsoleItem(item) &&
            (!isNavigationGroup(item) ||
              buildConsoleNavigation(
                zoneMetadata?.find(
                  (zone) => zone.zone_type_id === ZONE_TYPES.ZONE_NAV_2
                )?.console_zone_objects ?? [],
                item.id
              ).length > 0)
          );
        })
      );
    }

    if (zoneTypeId === ZONE_TYPES.ZONE_NAV_2) {
      return zone?.console_zone_objects.filter((item) => {
        const isVisible = userCMDFetched
          ? true
          : item.is_auth_protected === false;

        if (!isVisible) {
          return false;
        }

        return isVisibleConsoleItem(item);
      });
    }

    return zone?.console_zone_objects.filter((item) => {
      return userCMDFetched || item.is_auth_protected === false;
    });
  }, [userCMDFetched, zone?.console_zone_objects, zoneMetadata, zoneTypeId]);

  const sortedItems = useMemo(() => {
    if (!visibleItems) {
      return null;
    }

    return [...visibleItems].sort(
      (a: ConsoleZoneObjectModel, b: ConsoleZoneObjectModel) => {
        return compareConsoleNavigationItems(a, b);
      }
    );
  }, [visibleItems]);

  const handleLogoClick = () => {
    updateSelectedFirstNav({});
    updateSelectedSecondNav({});
    navigate('/');
  };

  return (
    <div
      className="item flex flex-col p-1 gap-1"
      style={{
        backgroundColor:
          zoneTypeId == ZONE_TYPES.ZONE_NAV_1 ? '#1b2330' : '#252f3e',
        color: 'white',
      }}
    >
      {zoneTypeId === ZONE_TYPES.ZONE_NAV_1 && (
        <div
          className="flex justify-center items-center w-full"
          style={{ height: '75px' }}
          onClick={handleLogoClick}
        >
          <img src="/images/logo.svg" alt="Console Logo" className="mx-auto" />
        </div>
      )}
      {zoneTypeId === ZONE_TYPES.ZONE_NAV_2 && (
        <div
          className="flex p-2 items-center text-xl nav-2-app"
          style={{ minHeight: '75px' }}
        >
          <span>{selectedFirstNav.name?.toUpperCase()}</span>
        </div>
      )}
      {/* {items
        ?.sort(
          (a: ConsoleZoneObjectModel, b: ConsoleZoneObjectModel) =>
            (a.menu_order ?? 0) - (b.menu_order ?? 0)
        )
        ?.map((item) => (
          <MenuItem
            key={item.id}
            consoleZoneObject={item}
            zoneTypeId={zoneTypeId}
          />
        ))} */}
      <nav
        id="nav-list"
        className="custom-nav-list"
        aria-label="Console navigation"
      >
        {zoneTypeId === ZONE_TYPES.ZONE_NAV_2 ? (
          <NavigationTree
            nodes={buildConsoleNavigation(
              sortedItems ?? [],
              selectedFirstNav.id
            )}
          />
        ) : (
          sortedItems?.map((item) => (
            <MenuItem
              key={item.id}
              consoleZoneObject={item}
              zoneTypeId={zoneTypeId}
            />
          ))
        )}
      </nav>
      {isBuilder && (
        <div
          className="p-2 rounded-lg flex flex-col items-center cursor-pointer hover:bg-menu-item zoom-in"
          onClick={() => setIsWizardOpen(true)}
        >
          <Button icon="plus" />
        </div>
      )}
      <ZoneWizard
        isOpen={isWizardOpen}
        onClose={() => setIsWizardOpen(false)}
        zoneTypeId={Number(zoneTypeId)}
      />
    </div>
  );
};
export default ZoneRender;
