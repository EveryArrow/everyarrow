import { clsx, type ClassValue } from 'clsx';
import { twMerge } from 'tailwind-merge';

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}

export function formatDuration(ms: number): string {
  if (isNaN(ms) || ms <= 0) {
    return '0s';
  }

  const seconds = Math.floor(ms / 1000);
  const minutes = Math.floor(seconds / 60);
  const hours = Math.floor(minutes / 60);

  if (hours > 0) {
    return `${hours}h ${minutes % 60}m ${seconds % 60}s`;
  } else if (minutes > 0) {
    return `${minutes}m ${seconds % 60}s`;
  } else {
    return `${seconds}s`;
  }
}

// Helper function to determine if schema should be shown based on server type
export function hasSchemaProperty(serverType: string | undefined | null): boolean {
  if (!serverType) return false;
  const lowerType = serverType.toLowerCase();
  return lowerType.includes('postgresql') || 
         lowerType.includes('mysql') || 
         lowerType.includes('mssql');
}

// Helper function to determine if dataset should be shown (BigQuery)
export function hasDatasetProperty(serverType: string | undefined | null): boolean {
  if (!serverType) return false;
  return serverType.toLowerCase() === 'bigquery';
}

// Helper function to determine if bucket should be shown (S3)
export function hasBucketProperty(serverType: string | undefined | null): boolean {
  if (!serverType) return false;
  return serverType.toLowerCase() === 's3';
}

export function canCreateSyntheticTarget(
  serverType: string | undefined | null
): boolean {
  if (
    hasSchemaProperty(serverType) ||
    hasDatasetProperty(serverType) ||
    hasBucketProperty(serverType)
  ) {
    return true;
  }

  if (!serverType) return false;
  return ['sqlite', 'sftp', 'ftp', 'localfile'].includes(
    serverType.toLowerCase()
  );
}
