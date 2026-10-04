import { useState } from 'react';
import * as MdIcons from 'react-icons/md';
import { useZoneWizardStore } from '../../../store/zoneWizardStore';
import IconPickerDropDown from '../../IconPicker';

const UiIconStep = () => {
  const [selectedIcon, setSelectedIcon] = useState('');
  const updateUiIcon = useZoneWizardStore((state) => state.updateUiIcon);
  const Icon = selectedIcon
    ? MdIcons[selectedIcon as keyof typeof MdIcons]
    : undefined;

  const selectIcon = (value: string) => {
    setSelectedIcon(value);
    updateUiIcon(value);
  };

  return (
    <>
      <div className="text-2xl font-medium text-center">Choose an Icon</div>
      <div className="flex flex-col gap-4">
        <div className="text-center text-[#737680] text-base leading-5">
          Select an icon to represent this feature. The icon will help users
          quickly identify it in the interface.
        </div>
      </div>
      <div className="m-auto flex h-full w-full flex-col items-center justify-center gap-4 text-center">
        <div className="w-full max-w-lg">
          <IconPickerDropDown data={{ value: selectedIcon, setValue: selectIcon }} />
        </div>
        <div className="text-5xl" aria-live="polite">
          {Icon ? <Icon aria-label={selectedIcon} /> : <span className="text-base text-slate-500">No icon selected</span>}
        </div>
      </div>
    </>
  );
};

export default UiIconStep;
