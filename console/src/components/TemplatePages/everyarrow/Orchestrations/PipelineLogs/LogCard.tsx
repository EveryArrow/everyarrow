import { Terminal } from 'lucide-react';
import { PipelineStatus } from '../../../../../types/pipeline';
import { Card, CardContent, CardHeader, CardTitle } from '../../../../card';
import { Skeleton } from '../../../../skeleton';
import { Badge } from '../../../../badge';
import { formatDuration } from '../../../../../lib/utils';

interface LogCardProps {
  isLoading: boolean;
  pipelineName: string;
  pipelineExecutionId: string;
  status: PipelineStatus;
  duration: number;
  hasStatistics?: boolean;
}

export function LogCard({
  isLoading,
  pipelineName,
  pipelineExecutionId,
  status,
  duration,
  hasStatistics = false,
}: LogCardProps) {
  const getStatusColor = (status: PipelineStatus) => {
    switch (status) {
      case 'SUCCESSFUL':
        return 'bg-green-100 text-green-800 border-green-300';
      case 'COMPLETED_WITH_ERRORS':
        return 'bg-yellow-100 text-yellow-800 border-yellow-300';
      case 'FAILED':
        return 'bg-red-100 text-red-800 border-red-300';
      case 'IN_PROGRESS':
        return 'bg-blue-100 text-blue-800 border-blue-300';
      case 'QUEUED':
      case 'WAITING':
        return 'bg-orange-100 text-orange-800 border-orange-300';
      default:
        return 'bg-slate-100 text-slate-800 border-slate-300';
    }
  };

  return (
    <Card className="bg-white border-slate-200">
      <CardHeader className="pb-3">
        <CardTitle className="text-lg font-medium flex items-center">
          <Terminal className="h-5 w-5 mr-2 text-slate-700" />
          Pipeline Execution Logs
        </CardTitle>
      </CardHeader>
      <CardContent className="pt-0">
        <div className={`grid ${hasStatistics ? 'grid-cols-3' : 'grid-cols-4'} gap-4`}>
          <div>
            <p className="text-sm font-medium text-slate-500">Pipeline</p>
            {isLoading ? (
              <Skeleton className="h-6 w-32" />
            ) : (
              <p className="text-base font-semibold text-slate-900">
                {pipelineName}
              </p>
            )}
          </div>
          <div>
            <p className="text-sm font-medium text-slate-500">Run ID</p>

            <p className="text-base font-semibold text-slate-900">
              {pipelineExecutionId || 'N/A'}
            </p>
          </div>
          <div>
            <p className="text-sm font-medium text-slate-500">Status</p>
            {isLoading ? (
              <Skeleton className="h-6 w-20" />
            ) : (
              <Badge variant="outline" className={getStatusColor(status)}>
                {status.replace(/_/g, ' ').toUpperCase()}
              </Badge>
            )}
          </div>
          {!hasStatistics && (
            <>
              <div>
                <p className="text-sm font-medium text-slate-500">Total Duration</p>
                {isLoading ? (
                  <Skeleton className="h-6 w-24" />
                ) : (
                  <p className="text-base font-semibold text-slate-900">
                    {formatDuration(duration || 0)}
                  </p>
                )}
              </div>
            </>
          )}
        </div>
      </CardContent>
    </Card>
  );
}
