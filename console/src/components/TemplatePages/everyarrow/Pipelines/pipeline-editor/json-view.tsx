import { FC } from 'react';
import { usePipelineStore } from './store';
import { Card, CardContent } from "../../../../card";


export const JSONView: FC = () => {
  const pipelineMetadata = usePipelineStore((state) => state.metadata);

  return (
    <Card className="mb-6">
      <CardContent className="bg-white">
        <div className="w-fwull h-full">
          <pre className="whitespace-pre-wrap">
            {JSON.stringify(pipelineMetadata, null, 2)}
          </pre>
        </div>
      </CardContent>
    </Card>
  );
};