import { useState } from 'react';
import * as Popover from '@radix-ui/react-popover';
import { ChevronDown } from 'lucide-react';
import { Button, ScrollView } from '../everyarrow-controls';
import IconPicker from './IconPicker';

interface PickerProps {
  data: {
    value: string;
    setValue: (val: string) => void;
  };
}

const IconPickerDropDownComponent = (props: PickerProps) => {
  const [selectedIcon, setSelectedIcon] = useState(props.data.value);
  const [isDropDownOpened, setIsDropDownOpened] = useState(false);

  const onSelectionChanged = (selectionChangedArgs: {
    selectedIcon: string;
  }) => {
    setSelectedIcon(selectionChangedArgs.selectedIcon);
    setIsDropDownOpened(false);
    props.data.setValue(selectionChangedArgs.selectedIcon);
  };

  return (
    <Popover.Root open={isDropDownOpened} onOpenChange={setIsDropDownOpened}>
      <Popover.Trigger asChild>
        <Button type="button" stylingMode="outlined" className="w-full justify-between" aria-label="Choose icon">
          <span>{selectedIcon || 'Choose an icon'}</span><ChevronDown className="h-4 w-4" />
        </Button>
      </Popover.Trigger>
      <Popover.Portal>
        <Popover.Content align="start" sideOffset={4} className="z-50 h-60 w-[min(500px,calc(100vw-2rem))] rounded-md border bg-white p-2 shadow-xl">
          <ScrollView width="100%" height="100%"><IconPicker onSelectionChanged={onSelectionChanged} /></ScrollView>
        </Popover.Content>
      </Popover.Portal>
    </Popover.Root>
  );
};

export default IconPickerDropDownComponent;
