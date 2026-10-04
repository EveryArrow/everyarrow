import { TextArea, TextBox } from '../../everyarrow-controls';
import { useZoneWizardStore } from '../../../store/zoneWizardStore';

const NameStep = () => {
  const updateName = useZoneWizardStore((state) => state.updateName);
  const name = useZoneWizardStore((state) => state.name);
  const updateDescription = useZoneWizardStore(
    (state) => state.updateDescription
  );
  const description = useZoneWizardStore((state) => state.description);

  const handleNameChange = (val: string) => {
    updateName(val);
  };
  const handleDescriptionChange = (val: string) => {
    updateDescription(val);
  };

  return (
    <>
      <div className="text-2xl font-medium text-center">Name Your Feature</div>
      <div className="flex flex-col gap-4">
        <div className="text-center text-[#737680] text-base leading-5">
          Enter a name and a brief description for this feature. This will help
          you easily recognize it and understand its purpose.
        </div>
      </div>
      <div className="w-full m-auto h-full text-center flex flex-col items-center gap-6">
        <TextBox
          className="h-10"
          value={name}
          onValueChange={(val) => handleNameChange(val)}
          label="Name"
        />
        <TextArea
          className="h-20"
          value={description}
          onValueChange={(val) => handleDescriptionChange(val)}
          label="Description"
        />
      </div>
    </>
  );
};

export default NameStep;
