import { SupportedServer } from '../models/everyarrow/SupportedServer';
import CustomerServer from '../models/everyarrow/CustomerServer';

type SupportableServer = {
  name?: string;
  server_type?: string;
  supported_server_id?: number;
  id?: number;
};

const MATRIX_SUPPORTED_IDS = new Set([
  8, // BigQuery
  9, // Dropbox
  10, // Ibm
  11, // Azure
  12, // DigitalOcean
  14, // GCS
  15, // FTP
  16, // SFTP
  17, // GoogleDrive
  18, // LocalFile
  19, // S3
  20, // Snowflake
  22, // PostgreSQL
  23, // MySQL
  24, // MSSQL
  257, // SQLite
]);

const MATRIX_SUPPORTED_NAMES = new Set([
  'bigquery',
  'dropbox',
  'ibm',
  'azure',
  'digitalocean',
  'gcs',
  'ftp',
  'sftp',
  'googledrive',
  'localfile',
  's3',
  'snowflake',
  'postgresql',
  'mysql',
  'mssql',
  'sqlite',
]);

const normalize = (value: string | null | undefined) =>
  (value ?? '').trim().toLowerCase();

export const isMatrixSupportedServer = (
  server: SupportedServer | CustomerServer | SupportableServer | null | undefined
) => {
  if (!server) {
    return false;
  }

  const supportedServerId = 'supported_server_id' in server
    ? server.supported_server_id
    : undefined;
  const serverId = 'id' in server ? server.id : undefined;

  if (
    (typeof supportedServerId === 'number' && MATRIX_SUPPORTED_IDS.has(supportedServerId)) ||
    (typeof serverId === 'number' && MATRIX_SUPPORTED_IDS.has(serverId))
  ) {
    return true;
  }

  const candidates = [normalize(server.name), normalize('server_type' in server ? server.server_type : undefined)].filter(Boolean);
  return candidates.some((candidate) => MATRIX_SUPPORTED_NAMES.has(candidate));
};

export const matrixSupportLabel = (
  server: SupportedServer | CustomerServer | SupportableServer | null | undefined
) => {
  if (!server) {
    return 'Unsupported';
  }

  const supportedServerId = 'supported_server_id' in server
    ? server.supported_server_id
    : undefined;
  const serverId = 'id' in server ? server.id : undefined;

  if (
    (typeof supportedServerId === 'number' && MATRIX_SUPPORTED_IDS.has(supportedServerId)) ||
    (typeof serverId === 'number' && MATRIX_SUPPORTED_IDS.has(serverId))
  ) {
    return 'Supported';
  }

  const candidates = [normalize(server.name), normalize('server_type' in server ? server.server_type : undefined)];
  return candidates.some((candidate) => MATRIX_SUPPORTED_NAMES.has(candidate))
    ? 'Supported'
    : 'Unsupported';
};
