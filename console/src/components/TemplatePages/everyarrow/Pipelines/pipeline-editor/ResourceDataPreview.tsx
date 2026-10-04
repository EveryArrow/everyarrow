import React, { useEffect } from 'react';
import useSWR from 'swr';
import { Button } from '../../../../button';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '../../../../table';
import { RefreshCw } from 'lucide-react';
import { toast } from 'sonner';
import { usePipelineStore } from './store';

interface PreviewRow {
  [key: string]: unknown;
}

interface PreviewApiResponse extends Array<PreviewRow> {}

// --- Fetcher ---
import { sendQuery } from '../../../../../hooks/useBackend';

const fetchPreview = async (
  pipelineId: string
): Promise<PreviewApiResponse> => {
  const result = await sendQuery(
    null,
    { type: 'preview', params: { id: pipelineId } },
    600000
  );
  return result;
};

export const ResourceDataPreview: React.FC = () => {
  const { metadata } = usePipelineStore();

  // Get source fields from the source resource
  const fields = metadata.sourceResourceToProcess?.fields || [];

  const disabled = !fields || fields.length === 0;

  const { data, error, isValidating, mutate } = useSWR(
    metadata.id && fields.length > 0 ? ['preview', metadata.id] : null,
    () => fetchPreview(metadata.id),
    { revalidateOnFocus: false }
  );

  useEffect(() => {
    if (error) {
      toast.error(
        typeof error === 'string'
          ? error
          : error?.message || 'Failed to fetch preview data'
      );
    }
  }, [error]);

  const handleFetch = () => {
    mutate();
  };

  return (
    <div className="flex flex-col">
      <div className="flex justify-between items-center mb-4">
        <h3 className="text-sm font-medium">Data Preview</h3>
        <Button
          size="sm"
          onClick={handleFetch}
          className="bg-primary hover:bg-primary/90"
          disabled={isValidating || disabled}
        >
          <RefreshCw
            className={`mr-2 h-4 w-4 ${isValidating ? 'animate-spin' : ''}`}
          />
          {isValidating ? 'Loading...' : 'Fetch Preview'}
        </Button>
      </div>
      {error && (
        <div className="text-red-500 text-sm mb-2">
          Error fetching preview data.
        </div>
      )}
      <div className="overflow-x-auto border rounded max-w-full">
        <Table className="w-full">
          <TableHeader>
            <TableRow>
              {fields.map((field) => (
                <TableHead key={field.name}>{field.name}</TableHead>
              ))}
            </TableRow>
          </TableHeader>
          <TableBody>
            {data && data.length > 0 ? (
              data.map((row: PreviewRow, idx: number) => (
                <TableRow key={idx}>
                  {fields.map((field) => (
                    <TableCell key={field.name}>{typeof row[field.name] === 'object' ? JSON.stringify(row[field.name]) : String(row[field.name] ?? '')}</TableCell>
                  ))}
                </TableRow>
              ))
            ) : (
              <TableRow>
                <TableCell
                  colSpan={fields.length}
                  className="text-center text-muted-foreground"
                >
                  {isValidating ? 'Loading...' : 'No preview data'}
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </div>
    </div>
  );
};
