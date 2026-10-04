import {
  SelectBox,
  TextBox,
  type ValueChangedEvent,
} from '../../everyarrow-controls';
import { useZoneWizardStore } from '../../../store/zoneWizardStore';
import { CONSOLE_ALIGNMENT_OPTIONS } from '../../../models/ConsoleAlignment';

const SignalStep = () => {
  const updateSignal = useZoneWizardStore((state) => state.updateSignal);
  const signal = useZoneWizardStore((state) => state.signal);
  const updateAlign = useZoneWizardStore((state) => state.updateAlign);
  const align = useZoneWizardStore((state) => state.align);

  const handleAlignChange = (e: ValueChangedEvent<string>) => {
    updateAlign(e.value);
  };

  const handleSignalChange = (val: string) => {
    updateSignal(val);
  };

  return (
    <>
      <div className="text-2xl font-medium text-center">
        Configure Toolbar Actions
      </div>
      <div className="flex flex-col gap-4">
        <div className="text-center text-[#737680] text-base leading-5">
          Enter the action it should perform when clicked (the signal). Then,
          select whether it should be aligned to the left or right of the
          toolbar.
        </div>
      </div>
      <div className="w-full m-auto h-full text-center flex flex-col items-center gap-6">
        <TextBox
          className="h-10"
          value={signal}
          onValueChange={(val) => handleSignalChange(val)}
          label="Signal"
        />
        <SelectBox
          className="h-10"
          items={CONSOLE_ALIGNMENT_OPTIONS}
          valueExpr="value"
          displayExpr="label"
          onValueChanged={handleAlignChange}
          value={align}
          showClearButton
          label="Alignment"
        />
      </div>
    </>
  );
};

export default SignalStep;
