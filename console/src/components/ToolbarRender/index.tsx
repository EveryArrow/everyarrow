import { Button } from '../everyarrow-controls';
import { useParams } from 'react-router-dom';
import { useSearchParams } from 'react-router-dom';
import { getToolbarItems } from '../../utils';
import { ConsoleZoneModel } from '../../models/ConsoleZoneModel';
import ToolbarItem from './ToolbarItem';
import { useDevModeStore } from '../../store/devModeStore';
import { useEffect, useState } from 'react';
import { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';
import ZoneWizard from '../ZoneRender/ZoneWizard';
import { ZONE_TYPES } from '../../enums/ZoneTypes';
import { TEMPLATE_TYPES } from '../../enums/TemplateTypes';
import { useConsoleStore, useUserCMDFetched } from '../../store/consoleStore';
import {
  WORKSPACE_TOOLBAR_ACTIONS_ID,
  WORKSPACE_TOOLBAR_PRIMARY_ID,
} from '../WorkspaceToolbar';

interface ToolbarRenderProps {
  zoneMetadata: ConsoleZoneModel[] | undefined;
}

const HIDE_FOUNDRY_TOOLBAR_TEMPLATES = new Set([
  TEMPLATE_TYPES.PIPELINE_GROUP_SELECT_BOX,
  TEMPLATE_TYPES.PIPELINE_SELECT_BOX,
  TEMPLATE_TYPES.PERCH_ENV_SELECT_BOX,
  TEMPLATE_TYPES.PERCH_GLOBAL_FILTERS,
]);

const ToolbarRender = ({ zoneMetadata }: ToolbarRenderProps) => {
  const userCMDFetched = useUserCMDFetched();
  const [isWizardOpen, setIsWizardOpen] = useState<boolean>(false);
  const [toolbarItems, setToolbarItems] = useState<ConsoleZoneObjectModel[]>();
  const isBuilder = useDevModeStore((state) => state.isBuilder);
  const consoleInfo = useConsoleStore((state) => state.consoleInfo);
  const params = useParams();
  const [searchParams] = useSearchParams();
  const currentFirstNav = params.firstNav;
  const currentSecondNav = params.secondNav;
  const pipelinesTab = searchParams.get('workspace_tab');
  const isFoundryRoute =
    currentFirstNav === 'foundry' || currentFirstNav === 'api-builder';
  const isAligned = (item: ConsoleZoneObjectModel, align: 'left' | 'right') =>
    item.align?.toLowerCase() === align;
  const isGlobal = (item: ConsoleZoneObjectModel) =>
    item.parent_id == null || item.parent_id === consoleInfo?.console_uuid;

  useEffect(() => {
    const items = getToolbarItems(
      zoneMetadata,
      currentFirstNav === 'pipelines' &&
        pipelinesTab &&
        pipelinesTab !== 'pipelines'
        ? 'orchestrations'
        : currentFirstNav,
      currentSecondNav,
      consoleInfo
    );
    setToolbarItems(
      items?.filter((item) => {
        if (
          item.template_type === TEMPLATE_TYPES.APPLICATION_SELECT_BOX ||
          item.component_key_name === 'application-select'
        ) {
          return false;
        }

        if (!userCMDFetched && item.is_auth_protected !== false) {
          return false;
        }

        if (
          isFoundryRoute &&
          (item.template_type != null && HIDE_FOUNDRY_TOOLBAR_TEMPLATES.has(item.template_type))
        ) {
          return false;
        }

        return true;
      })
    );
  }, [
    currentFirstNav,
    currentSecondNav,
    consoleInfo,
    isFoundryRoute,
    pipelinesTab,
    userCMDFetched,
    zoneMetadata,
  ]);

  return (
    <div
      className="item h-full overflow-x-auto px-4 py-1"
      style={{ backgroundColor: '#252f3e', minHeight: '48px' }}
    >
      <div className="flex w-full min-w-max items-center justify-between gap-2">
        <div
          className="flex min-w-0 flex-1 items-center gap-2"
          style={{ color: 'white' }}
        >
          {toolbarItems
            ?.filter((item) => isAligned(item, 'left') && isGlobal(item)
              && item.template_type !== TEMPLATE_TYPES.CONSOLE_LOGO)
            ?.sort((a, b) => (a.menu_order ?? 0) - (b.menu_order ?? 0))
            ?.map((item) => <ToolbarItem key={item.id} toolbarItem={item} />)}
          <div
            id={WORKSPACE_TOOLBAR_PRIMARY_ID}
            className="flex shrink-0 items-center gap-3"
          />
          {/* Logo items will be rendered separately */}
          {toolbarItems
            ?.filter(
              (item) =>
                isAligned(item, 'left') &&
                !isGlobal(item) &&
                item.template_type !== TEMPLATE_TYPES.CONSOLE_LOGO
            )
            ?.sort(
              (a: ConsoleZoneObjectModel, b: ConsoleZoneObjectModel) =>
                (a.menu_order ?? 0) - (b.menu_order ?? 0)
            )
            ?.map((item) => (
              <ToolbarItem key={item.id} toolbarItem={item} />
            ))}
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
            zoneTypeId={ZONE_TYPES.ZONE_TOOLBAR}
          />
        </div>

        {/* Center logo */}
        <div className="flex shrink-0 justify-center">
          {toolbarItems
            ?.filter(
              (item) => item.template_type === TEMPLATE_TYPES.CONSOLE_LOGO
            )
            ?.map((item) => (
              <ToolbarItem key={item.id} toolbarItem={item} />
            ))}
        </div>

        <div
          className="flex h-full shrink-0 flex-row items-center justify-end gap-4"
          style={{ color: 'white' }}
        >
          <div
            id={WORKSPACE_TOOLBAR_ACTIONS_ID}
            className="flex shrink-0 items-center justify-end gap-2"
          />
          {toolbarItems
            ?.filter((item) => isAligned(item, 'right'))
            ?.sort(
              (a: ConsoleZoneObjectModel, b: ConsoleZoneObjectModel) =>
                (a.menu_order ?? 0) - (b.menu_order ?? 0)
            )
            ?.map((item) => (
              <ToolbarItem key={item.id} toolbarItem={item} />
            ))}
        </div>
      </div>
    </div>
  );
};

export default ToolbarRender;
