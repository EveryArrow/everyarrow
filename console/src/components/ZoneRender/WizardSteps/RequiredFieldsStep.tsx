import { TextBox } from '../../everyarrow-controls';
import { TemplateModel } from '../../../models/TemplateModel';
import { useZoneWizardStore } from '../../../store/zoneWizardStore';

const RequiredFieldsStep = ({ template }: { template: TemplateModel }) => {
  const updateRequiredFields = useZoneWizardStore(
    (state) => state.updateRequiredFields
  );
  const fields = template.required_fields;

  const handleChange = (key: string, value: string) => {
    updateRequiredFields(key, value);
  };

  return (
    <>
      <div className="text-2xl font-medium text-center">Required Fields</div>
      <div className="flex flex-col gap-4">
        <div className="text-center text-[#737680] text-base leading-5">
          {fields && fields.length > 0
            ? 'Please enter all the details that are required for your selected template.'
            : 'This template does not require any additional field. Proceed to next step!'}
        </div>
      </div>
      <div className="w-full m-auto h-full text-center flex justify-center">
        {fields && fields.length > 0 && (
          <div className="flex flex-col gap-2">
            {fields.map((field) => (
              <div key={field} className="flex gap-2 items-center">
                <label className="w-40">{field}</label>
                <TextBox
                  className="h-10"
                  onValueChange={(val) => handleChange(field, val)}
                  placeholder="Enter your value..."
                />
              </div>
            ))}
          </div>
        )}
      </div>
    </>
  );
};

export default RequiredFieldsStep;
