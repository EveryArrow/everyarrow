import { DagNode } from '../../../../../types/pipeline';
import { Card, CardContent } from '../../../../card';
import { PipelineDag } from './PipelineDag';

interface GraphViewProps {
  nodes: DagNode[];
  isLoading: boolean;
  selectedExecutionId: string | undefined;
}

export function GraphView({
  nodes,
  isLoading,
  selectedExecutionId,
}: GraphViewProps) {
  return (
    <Card className="min-h-[600px] bg-white border-slate-200">
      <CardContent className="p-0 h-full">
        <PipelineDag
          nodes={nodes}
          isLoading={isLoading}
          selectedExecutionId={selectedExecutionId}
        />
      </CardContent>
    </Card>
  );
}
