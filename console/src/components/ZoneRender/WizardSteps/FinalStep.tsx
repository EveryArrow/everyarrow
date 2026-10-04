/* eslint-disable react/no-unescaped-entities */
import { useEffect } from 'react';
import HtmlEditor from '../../HtmlEditor';

const FinalStep = ({ setFinalStep }: { setFinalStep: () => void }) => {
  useEffect(() => {
    setFinalStep();
  }, []);

  const handleValueChanged = (e: { value: string }) => {
    const htmlContent = e.value; // Fetch the text content as an HTML string
    console.log('HTML Content:', htmlContent);
  };

  return (
    <>
      <div className="text-2xl font-medium text-center">Final Touches</div>

      <div className="flex flex-col gap-4">
        <div className="text-center text-[#737680] text-base leading-5">
          Enter a prompt to guide the AI in generating the code for your
          feature. When you're ready, click 'Finish' to complete the setup.
        </div>
      </div>
      <div className="w-full m-auto h-full text-center flex justify-center">
        <HtmlEditor
          onValueChanged={handleValueChanged}
          defaultValue=""
          height={300}
          width="100%"
          placeholder="Enter your content here..."
        />
      </div>
    </>
  );
};

export default FinalStep;
