import { useState } from 'react';
import { TextBox } from '../../everyarrow-controls';
import { useZoneWizardStore } from '../../../store/zoneWizardStore';

const EmbeddedPathStep = () => {
  const [path, setPath] = useState('');
  const updateEmbeddedPath = useZoneWizardStore(
    (state) => state.updateEmbeddedPath
  );
  const embeddedPath = useZoneWizardStore((state) => state.embeddedPath);

  const handleChange = (val: string) => {
    setPath(val);
    updateEmbeddedPath(val);
  };

  return (
    <>
      <div className="text-2xl font-medium text-center">
        Set the Navigation Path
      </div>
      <div className="flex flex-col gap-4">
        <div className="text-center text-[#737680] text-base leading-5">
          Enter the URL path for this feature. This path will be used to
          navigate to the new page when users click on it.
        </div>
      </div>
      <div className="w-full m-auto h-full text-center flex justify-center">
        <div className="flex flex-col gap-2">
          <TextBox
            className="h-10"
            value={embeddedPath}
            onValueChange={(val) => handleChange(val)}
            label="Embedded Path"
            placeholder="/"
          />
          {(embeddedPath || path) && (
            <span>https://exmaple.com/{embeddedPath || path}</span>
          )}
        </div>
      </div>
    </>
  );
};

export default EmbeddedPathStep;
