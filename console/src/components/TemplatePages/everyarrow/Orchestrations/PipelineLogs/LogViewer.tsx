import { useRef, useEffect, useMemo, useState } from 'react';
import { Download, AlertCircle } from 'lucide-react';
import { NO_LOGS_FOUND_STRING } from './executionSummaryParser';
import { Skeleton } from '../../../../skeleton';
import { Button } from '../../../../button';
import { toast } from 'sonner';
import { sendQuery } from '../../../../../hooks/useBackend';

interface LogViewerProps {
  logs: string[];
  pipelineMetadataId?: string;
  pipelineExecutionId?: string;
  orchestrationId?: string;
  pipelineGroupExecutionId?: string;
  pipelineName?: string;
}

export function LogViewer({
  logs,
  pipelineMetadataId,
  pipelineExecutionId,
  orchestrationId,
  pipelineGroupExecutionId,
  pipelineName,
}: LogViewerProps) {
  const [isLoadingErrors, setIsLoadingErrors] = useState(false);
  const logContainerRef = useRef<HTMLDivElement>(null);
  const logsComponent = useMemo(() => {
    return logs.length === 1 && logs[0] === NO_LOGS_FOUND_STRING ? (
      <div className="p-4 space-y-2">
        <Skeleton className="h-4 w-full bg-slate-100" />
        <Skeleton className="h-4 w-3/4 bg-slate-100" />
        <Skeleton className="h-4 w-5/6 bg-slate-100" />
        <Skeleton className="h-4 w-2/3 bg-slate-100" />
      </div>
    ) : logs.length === 0 ? (
      <div className="p-4 text-slate-400 italic">No logs available</div>
    ) : (
      <table className="w-full border-collapse">
        <tbody>
          {logs.map((log, index) => (
            <tr key={index} className="hover:bg-slate-50">
              <td className="text-right py-0 px-2 border-r border-slate-200 bg-slate-50 text-slate-500 select-none w-12">
                {index + 1}
              </td>
              <td className="py-0 px-4 whitespace-pre-wrap break-all">{log}</td>
            </tr>
          ))}
        </tbody>
      </table>
    );
  }, [logs]);

  // Auto-scroll to bottom when logs update
  useEffect(() => {
    if (logContainerRef.current) {
      logContainerRef.current.scrollTop = logContainerRef.current.scrollHeight;
    }
  }, [logs]);

  const handleDownload = () => {
    const blob = new Blob([logs.join('\n')], { type: 'text/plain' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `pipeline-logs-${new Date().toISOString()}.txt`;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
  };

  const handleDownloadErrors = async () => {
    if (!pipelineMetadataId || !pipelineExecutionId) {
      toast.error('Pipeline metadata ID or execution ID is missing');
      return;
    }

    setIsLoadingErrors(true);
    try {
      const response = await sendQuery(
        null,
        {
          type: 'get_pipeline_errors',
          params: {
            orchestration_id: orchestrationId,
            group_execution_id: pipelineGroupExecutionId,
            pipeline_id: pipelineMetadataId,
            pipeline_execution_id: pipelineExecutionId,
            pipeline_name: pipelineName,
          },
        },
        null // Use default timeout
      );

      if (response && response.content) {
        // Download the error logs content as a file
        const blob = new Blob([response.content], { type: 'text/plain' });
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = `pipeline-errors-${pipelineName || pipelineMetadataId}-${new Date().toISOString()}.txt`;
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
        URL.revokeObjectURL(url);
      } else if (response && response.error) {
        toast.error(response.error);
      } else {
        toast.info('No error logs found');
      }
    } catch (error) {
      toast.error(
        'Unable to get error logs. Error: ' + (error as Error).message,
        {
          duration: 3000,
        }
      );
    } finally {
      setIsLoadingErrors(false);
    }
  };

  return (
    <div className="flex flex-col h-[600px]">
      <div className="flex justify-between items-center p-4 border-b border-slate-200">
        <h3 className="font-medium text-slate-900">Execution Logs</h3>
        <div className="flex gap-2">
          <Button
            variant="outline"
            size="sm"
            onClick={handleDownload}
            disabled={logs.length === 1 && logs[0] === NO_LOGS_FOUND_STRING}
            className="text-slate-700"
          >
            <Download className="h-4 w-4 mr-1" />
            Download Logs
          </Button>
          <Button
            variant="outline"
            size="sm"
            onClick={handleDownloadErrors}
            disabled={
              !pipelineMetadataId || !pipelineExecutionId || isLoadingErrors
            }
            className="text-slate-700"
          >
            <AlertCircle className="h-4 w-4 mr-1" />
            {isLoadingErrors ? 'Loading...' : 'Download Errors'}
          </Button>
        </div>
      </div>

      <div
        ref={logContainerRef}
        className="flex-1 overflow-auto bg-white p-0 font-mono text-sm text-slate-900 border border-slate-200"
        style={{ fontFamily: 'Courier New, Courier, monospace' }}
      >
        {logsComponent}
      </div>
    </div>
  );
}
