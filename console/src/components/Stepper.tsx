import { FaCheck } from 'react-icons/fa';

interface StepperProps {
  steps: string[];
  currentStep: number;
  updateStep?: (newVal: number) => void;
}

const Stepper = ({ steps, currentStep, updateStep }: StepperProps) => {
  return (
    <div className="px-6 pt-1 border-b border-gray-200 box-border">
      <div className="flex justify-between items-center">
        {steps.map((step, index) => (
          <div
            key={index}
            className={`relative flex flex-col items-center flex-1 pb-1 ${
              index === currentStep
                ? 'border-b-4 border-[#FF9935]'
                : 'border-b-4 border-transparent'
            } ${index <= currentStep ? 'text-[#FF9935]' : 'text-gray-400'}`}
            onClick={() => updateStep && updateStep(index)}
          >
            <div
              className={`w-7 h-7 flex items-center justify-center rounded-full border ${
                index <= currentStep
                  ? 'bg-[#FF9935] text-white border-[#FF9935]'
                  : 'bg-gray-200 border-gray-400'
              }`}
            >
              {index < currentStep ? (
                <span>
                  <FaCheck />
                </span>
              ) : (
                <span>{index + 1}</span>
              )}
            </div>
            <span className="mt-1 text-sm text-center">{step}</span>
          </div>
        ))}
      </div>
    </div>
  );
};

export default Stepper;
