import { useState, useRef } from 'react';
import { v4 as uuidv4 } from 'uuid';
import { sendQuery } from '../../hooks/useBackend';
import { toast } from 'sonner';
import { Button, DateBox, Popup, SelectBox } from '../everyarrow-controls';
import useSWR from 'swr';
import { usePerchStore } from '../../store/perchStore';
import { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';
import { FilterSettings } from '../../models/Perch';
import {
  buildPerchFilterOptions,
  normalizePerchFilterValue,
  perchFilterSelectValue,
  PERCH_FILTER_COPY,
} from '../../models/PerchFilterOptions';
import { unwrapArrayResponse } from '../../utils/unwrapResponse';

interface ToolbarItemProps {
  toolbarItem?: ConsoleZoneObjectModel;
}

const PerchGlobalFilters = ({ toolbarItem }: ToolbarItemProps) => {
  const { updateEnvironments, filterSettings, updateFilterSettings } =
    usePerchStore();

  const [showPopup, setShowPopup] = useState(false);
  const [pendingFilters, setPendingFilters] = useState({ ...filterSettings }); // Local state for pending changes

  const id = useRef(`key${uuidv4().replace(/-/g, '')}`);

  const { data: environments, isLoading } = useSWR<{ name: string }[]>(
    ['get_environments', {}],
    async ([type, params]) =>
      unwrapArrayResponse<{ name: string }>(
        await sendQuery(null, { type, params }),
        'Loading Perch environments'
      ),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onSuccess: (data) => {
        updateEnvironments(data.map((item) => item.name));
        // handleChange('environment', data[0].name);
      },
      onError: (error) => {
        toast.error(error.message);
      },
    }
  );

  const { data: applicationNames } = useSWR<string[]>(
    ['get_all_instrument_unit_application_names', {}],
    async ([type, params]) =>
      unwrapArrayResponse<string>(
        await sendQuery(null, { type, params }),
        'Loading Perch applications'
      ),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onSuccess: () => {},
      onError: (error) => {
        toast.error(error.message);
      },
    }
  );

  const { data: systemNames } = useSWR<string[]>(
    ['get_all_instrument_unit_system_names', {}],
    async ([type, params]) =>
      unwrapArrayResponse<string>(
        await sendQuery(null, { type, params }),
        'Loading Perch systems'
      ),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onSuccess: () => {},
      onError: (error) => {
        toast.error(error.message);
      },
    }
  );

  const handleChange = <Field extends keyof FilterSettings>(
    field: Field,
    value: FilterSettings[Field]
  ) => {
    setPendingFilters((prev) => ({ ...prev, [field]: value }));
  };

  const handleSave = () => {
    updateFilterSettings(pendingFilters); // Commit pending changes to the global state
    setShowPopup(false); // Close the popup after saving
  };

  const filterWidgets = [
    {
      title: PERCH_FILTER_COPY.environment.label,
      element: (
        <SelectBox
          dataSource={buildPerchFilterOptions(
            environments?.map((item) => item.name),
            PERCH_FILTER_COPY.environment.allLabel
          )}
          valueExpr="value"
          displayExpr="label"
          value={perchFilterSelectValue(pendingFilters.environment)}
          onValueChanged={(e) =>
            handleChange('environment', normalizePerchFilterValue(e.value))
          }
          disabled={isLoading}
        />
      ),
    },
    {
      title: PERCH_FILTER_COPY.application_name.label,
      element: (
        <SelectBox
          dataSource={buildPerchFilterOptions(
            applicationNames,
            PERCH_FILTER_COPY.application_name.allLabel
          )}
          valueExpr="value"
          displayExpr="label"
          value={perchFilterSelectValue(pendingFilters.application_name)}
          onValueChanged={(e) =>
            handleChange('application_name', normalizePerchFilterValue(e.value))
          }
        />
      ),
    },
    {
      title: PERCH_FILTER_COPY.system_name.label,
      element: (
        <SelectBox
          dataSource={buildPerchFilterOptions(
            systemNames,
            PERCH_FILTER_COPY.system_name.allLabel
          )}
          valueExpr="value"
          displayExpr="label"
          value={perchFilterSelectValue(pendingFilters.system_name)}
          onValueChanged={(e) =>
            handleChange('system_name', normalizePerchFilterValue(e.value))
          }
        />
      ),
    },
    {
      title: PERCH_FILTER_COPY.start_date.label,
      element: (
        <DateBox
          value={pendingFilters.start_date || new Date()}
          onValueChanged={(e) => {
            const value = new Date(e.value);
            value.setHours(0, 0, 0, 0);
            handleChange('start_date', value.toISOString());
          }}
        />
      ),
    },
    {
      title: PERCH_FILTER_COPY.end_date.label,
      element: (
        <DateBox
          value={pendingFilters.end_date || new Date()}
          onValueChanged={(e) => {
            const value = new Date(e.value);
            value.setHours(23, 59, 59, 999);
            handleChange('end_date', value.toISOString());
          }}
        />
      ),
    },
  ];

  return (
    <>
      <div className="flex flex-col items-center">
        <Button
          id={id.current}
          text="Filters"
          icon={toolbarItem?.ui_icon || 'filter'}
          hint="Filters"
          onClick={() => {
            setPendingFilters({ ...filterSettings });
            setShowPopup(true);
          }}
        />
        <Popup
          visible={showPopup}
          title=""
          showTitle={false}
          width="450px"
          height="auto"
          position={{
            my: 'right top',
            at: 'right bottom',
            of: `#${id.current}`,
            collision: 'flipfit',
          }}
          onHiding={() => setShowPopup(false)}
          hideOnOutsideClick
        >
          <div className="w-full grid grid-cols-1 sm:grid-cols-2 gap-4 mt-2">
            {filterWidgets.map((filterWidget, key) => (
              <div
                key={key}
                className="flex flex-col w-full p-2 bg-gray-100 rounded-lg shadow-sm"
                aria-label={`Filter Widget: ${filterWidget.title}`}
              >
                <span className="mb-2 text-sm font-medium text-gray-700">
                  {filterWidget.title}
                </span>
                <div className="w-full">{filterWidget.element}</div>
              </div>
            ))}
          </div>
          <div className="flex justify-end mt-4 space-x-2">
            <button
              className="px-4 py-2 bg-gray-300 text-gray-700 rounded-lg"
              onClick={() => setShowPopup(false)}
            >
              Cancel
            </button>
            <button
              className="px-4 py-2 bg-[#FF9935] text-white rounded-lg"
              onClick={handleSave}
            >
              Apply filters
            </button>
          </div>
        </Popup>
      </div>
    </>
  );
};

export default PerchGlobalFilters;
