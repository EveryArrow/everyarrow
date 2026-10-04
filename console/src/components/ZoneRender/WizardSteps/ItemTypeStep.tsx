import {
  SelectionChangedEvent,
  SelectBox,
  ValueChangedEvent,
} from '../../everyarrow-controls';
import { useZoneWizardStore } from '../../../store/zoneWizardStore';
import { useTemplateStore } from '../../../store/templateStore';
import { useConsoleStore } from '../../../store/consoleStore';
import { ZONE_TYPES } from '../../../enums/ZoneTypes';
import { sendQuery } from '../../../hooks/useBackend';
import useSWR from 'swr';
import { TemplateModel } from '../../../models/TemplateModel';
import { toast } from 'sonner';
import Loader from '../../Loader';

interface ParentOption {
  id: string | number;
  name: string;
}

const parentOptions = (
  values: Array<{ id?: string | number; name?: string }> | undefined
): ParentOption[] =>
  (values ?? []).flatMap((value) =>
    value.id === undefined || value.name === undefined
      ? []
      : [{ id: value.id, name: value.name }]
  );

const ItemTypeStep = ({ zoneTypeId }: { zoneTypeId: number }) => {
  const { consoleMetadata, consoleInfo } = useConsoleStore();
  const { templates, updateSelectedTemplate, updateTemplates } =
    useTemplateStore();
  const updateItemType = useZoneWizardStore((state) => state.updateItemType);
  const itemType = useZoneWizardStore((state) => state.itemType);
  const updateConsoleZoneParent = useZoneWizardStore(
    (state) => state.updateConsoleZoneParent
  );
  const consoleZoneParent = useZoneWizardStore(
    (state) => state.consoleZoneParent
  );

  const { isLoading } = useSWR<TemplateModel[]>(
    ['get_templates', {}],
    ([type, params]) =>
      sendQuery(null, { type, params }),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onSuccess: (data) => {
        updateTemplates(data);
      },
      onError: (error) => {
        toast.error(error.message);
      },
    }
  );

  const navZones = consoleMetadata?.zones?.filter(
    (zone) =>
      zone.zone_type_id == ZONE_TYPES.ZONE_NAV_1 ||
      zone.zone_type_id == ZONE_TYPES.ZONE_NAV_2 ||
      zone.zone_type_id == ZONE_TYPES.ZONE_TOOLBAR
  );

  let options: ParentOption[] | undefined;
  const nav1ZoneObjects = navZones?.find(
    (zone) => zone.zone_type_id == ZONE_TYPES.ZONE_NAV_1
  )?.console_zone_objects;
  const nav2ZoneObjects = navZones?.find(
    (zone) => zone.zone_type_id == ZONE_TYPES.ZONE_NAV_2
  )?.console_zone_objects;
  const toolbarZoneObjects = navZones?.find(
    (zone) => zone.zone_type_id == ZONE_TYPES.ZONE_TOOLBAR
  )?.console_zone_objects;

  if (zoneTypeId == ZONE_TYPES.ZONE_NAV_1) {
    options =
      consoleInfo.console_uuid && consoleInfo.console_name
        ? [{ id: consoleInfo.console_uuid, name: consoleInfo.console_name }]
        : [];
  } else if (zoneTypeId == ZONE_TYPES.ZONE_NAV_2) {
    options = parentOptions(nav1ZoneObjects);
  } else if (zoneTypeId == ZONE_TYPES.ZONE_TOOLBAR) {
    options = [
      ...(consoleInfo.console_uuid && consoleInfo.console_name
        ? [{ id: consoleInfo.console_uuid, name: consoleInfo.console_name }]
        : []),
      ...parentOptions(nav1ZoneObjects),
      ...parentOptions(nav2ZoneObjects),
      ...parentOptions(toolbarZoneObjects),
    ];
  }

  const handleParentChange = (e: ValueChangedEvent<unknown>) => {
    updateConsoleZoneParent(String(e.value ?? ''));
  };

  const handleItemTypeChange = (e: SelectionChangedEvent<TemplateModel>) => {
    if (!e.selectedItem) return;
    updateSelectedTemplate(e.selectedItem);
    updateItemType(String(e.selectedItem.id ?? ''));
  };

  return (
    <>
      <div className="text-2xl font-medium text-center">
        Select a Template and Parent
      </div>
      <div className="flex flex-col gap-4">
        <div className="text-center text-[#737680] text-base leading-5">
          Choose a template type for this feature and specify where it will be
          placed within your interface. The template determines the
          functionality, and the location defines how it integrates into the
          overall structure.
        </div>
      </div>
      <div className="w-full m-auto h-full text-center flex flex-col items-center gap-6">
        {isLoading ? (
          <Loader />
        ) : (
          <SelectBox
            className="h-10"
            items={templates}
            displayExpr="name"
            valueExpr="id"
            onSelectionChanged={handleItemTypeChange}
            value={itemType}
            searchEnabled={true} // Enable search in the dropdown
            searchMode="contains"
            showClearButton // Optional: Allows clearing the selection
            label="Item Template"
          />
        )}
        <SelectBox
          className="h-10"
          items={options}
          displayExpr="name"
          valueExpr="id"
          onValueChanged={handleParentChange}
          value={consoleZoneParent}
          searchEnabled={true} // Enable search in the dropdown
          searchMode="contains"
          showClearButton // Optional: Allows clearing the selection
          label="Item Parent"
        />
      </div>
    </>
  );
};

export default ItemTypeStep;
