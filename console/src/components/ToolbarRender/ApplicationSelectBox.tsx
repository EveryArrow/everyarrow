import { useCallback, useEffect } from 'react';
import { SelectBox, type ValueChangedEvent } from '../everyarrow-controls';
import { useApplication } from '../../hooks/useApplication';
import { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';
import { useAppStore } from '../../store/appStore';

interface ToolbarItemProps {
  className?: string;
  text?: string;
  toolbarItem: ConsoleZoneObjectModel;
}

const ApplicationSelectBox = ({ className, text }: ToolbarItemProps) => {
  const { isLoading, error, data } = useApplication();
  const updateApp = useAppStore((state) => state.updateCurrentSelectBoxApp);
  const currentSelectBoxApp = useAppStore((state) => state.currentSelectBoxApp);

  useEffect(() => {
    if (data && data.length > 0) {
      updateApp(data[0].console_zone_object_uuid);
    }
  }, [data]);

  const onApplicationChange = useCallback((e: ValueChangedEvent<string>) => {
    updateApp(e.value);
  }, []);

  if (error) return <div>Failed to load applications</div>;

  return (
    <SelectBox
      placeholder={isLoading ? 'Loading…' : text}
      {...(data === undefined ? {} : { dataSource: data })}
      value={currentSelectBoxApp}
      displayExpr="name"
      valueExpr="console_zone_object_uuid"
      onValueChanged={onApplicationChange}
      {...(className === undefined ? {} : { className })}
      //   onInitialized={onInitialized}
      //   style={style}
      disabled={isLoading}
      stylingMode="outlined"
    />
  );
};

export default ApplicationSelectBox;
