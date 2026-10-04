import { unwrapResponse } from '../utils/unwrapResponse';

export const EXECUTION_CREDIT_STATUS_SERVICE =
  'event_manager.api.execution_credit_status';
export const EXECUTION_USAGE_SUMMARY_SERVICE =
  'event_manager.api.execution_usage_summary';

export interface ExecutionCreditUpgrade {
  required: boolean;
  action?: string;
  reason?: string;
  message?: string;
  localUpgradeAvailable?: boolean;
  cloudUpgradeAvailable?: boolean;
  url?: string;
}

export interface ExecutionCreditLicense {
  id?: string;
  licenseType?: string;
  status?: string;
  customerId?: string;
  installationId?: string;
  validFrom?: string;
  validUntil?: string;
}

export interface ExecutionCreditBalance {
  total: number;
  reserved: number;
  consumed: number;
  available: number;
}

export interface ExecutionCreditStatus {
  mode: string;
  ledgerAvailable: boolean;
  enforcementActive: boolean;
  reason?: string;
  message?: string;
  license?: ExecutionCreditLicense;
  credits: ExecutionCreditBalance;
  upgrade: ExecutionCreditUpgrade;
}

export interface ExecutionUsageGroup {
  key: string;
  executionType?: string;
  serviceType?: string;
  eventCount: number;
  creditsCharged: number;
  rowsRead: number;
  rowsWritten: number;
}

export interface ExecutionUsageSummary {
  licenseId?: string;
  from?: string;
  to?: string;
  totalEvents: number;
  creditsCharged: number;
  rowsRead: number;
  rowsWritten: number;
  succeeded: number;
  failed: number;
  byExecutionType: ExecutionUsageGroup[];
  byServiceType: ExecutionUsageGroup[];
}

export interface ExecutionCreditDenialPayload {
  reason?: string;
  creditsRequired: number;
  creditsAvailable: number;
  correlationId?: string;
  message?: string;
  upgrade?: ExecutionCreditUpgrade;
}

export class CreditLimitError extends Error {
  readonly payload: ExecutionCreditDenialPayload;

  constructor(payload: ExecutionCreditDenialPayload) {
    super(payload.message || 'Execution credits are required to continue.');
    this.name = 'CreditLimitError';
    this.payload = payload;
  }
}

export const isCreditLimitError = (value: unknown): value is CreditLimitError =>
  value instanceof CreditLimitError;

export const normalizeExecutionCreditStatus = (
  response: unknown
): ExecutionCreditStatus => {
  const payload = asRecord(unwrapCreditResponse(response));
  const creditsRecord = asRecord(payload.credits);
  const licenseRecord = asRecord(payload.license);
  const upgradeRecord = asRecord(payload.upgrade);

  const mode = readString(payload.mode) || 'unknown';
  const ledgerAvailable = readBoolean(payload.ledgerAvailable, true);
  const enforcementActive = readBoolean(payload.enforcementActive, mode === 'local');
  const reason = readString(payload.reason);
  const message = readString(payload.message);
  const license = normalizeLicense(licenseRecord);
  const credits = normalizeBalance(creditsRecord, payload);
  const upgrade = normalizeUpgrade(upgradeRecord, {
    required:
      readBoolean(upgradeRecord.required, false) ||
      reason === 'CREDITS_EXHAUSTED' ||
      reason === 'LICENSE_REQUIRED',
    ...(reason ? { reason } : {}),
    ...(message ? { message } : {}),
  });

  return {
    mode,
    ledgerAvailable,
    enforcementActive,
    ...(reason ? { reason } : {}),
    ...(message ? { message } : {}),
    ...(license ? { license } : {}),
    credits,
    upgrade,
  };
};

export const normalizeExecutionUsageSummary = (
  response: unknown
): ExecutionUsageSummary => {
  const payload = asRecord(unwrapCreditResponse(response));

  const licenseId = readString(payload.licenseId);
  const from = readString(payload.from);
  const to = readString(payload.to);
  return {
    ...(licenseId ? { licenseId } : {}),
    ...(from ? { from } : {}),
    ...(to ? { to } : {}),
    totalEvents: readNumber(payload.totalEvents),
    creditsCharged: readNumber(payload.creditsCharged),
    rowsRead: readNumber(payload.rowsRead),
    rowsWritten: readNumber(payload.rowsWritten),
    succeeded: readNumber(payload.succeeded),
    failed: readNumber(payload.failed),
    byExecutionType: normalizeGroups(payload.byExecutionType),
    byServiceType: normalizeGroups(payload.byServiceType),
  };
};

export const normalizeCreditDenialPayload = (
  response: unknown
): ExecutionCreditDenialPayload => {
  const payload = asRecord(unwrapCreditResponse(response));
  const reason = readString(payload.reason);
  const correlationId =
    readString(payload.correlationId) || readString(payload.correlation_id);
  const message = readString(payload.message);
  const upgrade = normalizeUpgrade(asRecord(payload.upgrade), {
    required: true,
    ...(reason ? { reason } : {}),
    ...(message ? { message } : {}),
  });

  return {
    ...(reason ? { reason } : {}),
    creditsRequired: readNumber(payload.creditsRequired),
    creditsAvailable: readNumber(payload.creditsAvailable),
    ...(correlationId ? { correlationId } : {}),
    ...(message ? { message } : {}),
    upgrade,
  };
};

export const creditDenialFromSearchParams = (
  params: URLSearchParams
): ExecutionCreditDenialPayload | null => {
  const reason = params.get('reason')?.trim();
  const required = params.get('required');
  const available = params.get('available');
  const message = params.get('message')?.trim();
  const correlationId = params.get('correlation_id')?.trim();

  if (!reason && required === null && available === null && !message) {
    return null;
  }

  return {
    ...(reason ? { reason } : {}),
    creditsRequired: numberFromString(required),
    creditsAvailable: numberFromString(available),
    ...(correlationId ? { correlationId } : {}),
    ...(message ? { message } : {}),
    upgrade: {
      required: true,
      ...(reason ? { reason } : {}),
      ...(message ? { message } : {}),
    },
  };
};

export const buildUpgradePlanUrl = (
  payload: ExecutionCreditDenialPayload,
  returnTo?: string
): string => {
  const params = new URLSearchParams();
  params.set('credit_limit', 'true');
  setParam(params, 'reason', payload.reason);
  setNumberParam(params, 'required', payload.creditsRequired);
  setNumberParam(params, 'available', payload.creditsAvailable);
  setParam(params, 'correlation_id', payload.correlationId);
  setParam(params, 'message', payload.message || payload.upgrade?.message);
  setParam(params, 'return_to', returnTo);
  return `/upgrade-plan?${params.toString()}`;
};

const normalizeLicense = (
  value: Record<string, unknown>
): ExecutionCreditLicense | undefined => {
  const license: ExecutionCreditLicense = {};
  setStringProperty(license, 'id', value.id);
  setStringProperty(license, 'licenseType', value.licenseType ?? value.license_type);
  setStringProperty(license, 'status', value.status);
  setStringProperty(license, 'customerId', value.customerId ?? value.customer_id);
  setStringProperty(
    license,
    'installationId',
    value.installationId ?? value.installation_id
  );
  setStringProperty(license, 'validFrom', value.validFrom ?? value.valid_from);
  setStringProperty(license, 'validUntil', value.validUntil ?? value.valid_until);
  return Object.keys(license).length === 0 ? undefined : license;
};

const normalizeBalance = (
  credits: Record<string, unknown>,
  fallback: Record<string, unknown>
): ExecutionCreditBalance => ({
  total: readNumber(credits.total ?? credits.totalCredits ?? fallback.totalCredits),
  reserved: readNumber(
    credits.reserved ?? credits.creditsReserved ?? fallback.creditsReserved
  ),
  consumed: readNumber(
    credits.consumed ?? credits.creditsConsumed ?? fallback.creditsConsumed
  ),
  available: readNumber(
    credits.available ?? credits.creditsAvailable ?? fallback.creditsAvailable
  ),
});

const normalizeUpgrade = (
  value: Record<string, unknown>,
  fallback: Pick<ExecutionCreditUpgrade, 'required'> &
    Partial<ExecutionCreditUpgrade>
): ExecutionCreditUpgrade => {
  const upgrade: ExecutionCreditUpgrade = {
    required: readBoolean(value.required, fallback.required),
  };
  setStringProperty(upgrade, 'action', value.action ?? fallback.action);
  setStringProperty(upgrade, 'reason', value.reason ?? fallback.reason);
  setStringProperty(upgrade, 'message', value.message ?? fallback.message);
  setBooleanProperty(
    upgrade,
    'localUpgradeAvailable',
    value.localUpgradeAvailable ?? value.local_upgrade_available
  );
  setBooleanProperty(
    upgrade,
    'cloudUpgradeAvailable',
    value.cloudUpgradeAvailable ?? value.cloud_upgrade_available
  );
  setStringProperty(upgrade, 'url', value.url ?? fallback.url);
  return upgrade;
};

const normalizeGroups = (value: unknown): ExecutionUsageGroup[] => {
  if (!Array.isArray(value)) {
    return [];
  }

  return value.map((item, index) => {
    const record = asRecord(item);
    const executionType = readString(record.executionType ?? record.execution_type);
    const serviceType = readString(record.serviceType ?? record.service_type);
    const key = readString(record.key) || executionType || serviceType || `group-${index}`;

    return {
      key,
      ...(executionType ? { executionType } : {}),
      ...(serviceType ? { serviceType } : {}),
      eventCount: readNumber(record.eventCount ?? record.event_count),
      creditsCharged: readNumber(record.creditsCharged ?? record.credits_charged),
      rowsRead: readNumber(record.rowsRead ?? record.rows_read),
      rowsWritten: readNumber(record.rowsWritten ?? record.rows_written),
    };
  });
};

const asRecord = (value: unknown): Record<string, unknown> =>
  value && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : {};

const unwrapCreditResponse = (response: unknown): unknown => {
  const unwrapped = unwrapResponse(response);
  const record = asRecord(unwrapped);
  const body = asRecord(record.body);

  if (Object.keys(body).length > 0) {
    return body;
  }

  return unwrapped;
};

const readString = (value: unknown): string | undefined => {
  if (typeof value !== 'string') {
    return undefined;
  }

  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : undefined;
};

const readNumber = (value: unknown): number => {
  if (typeof value === 'number' && Number.isFinite(value)) {
    return value;
  }

  if (typeof value === 'string') {
    return numberFromString(value);
  }

  return 0;
};

const numberFromString = (value: string | null | undefined): number => {
  if (value === null || value === undefined || value.trim().length === 0) {
    return 0;
  }

  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : 0;
};

const readBoolean = (value: unknown, fallback: boolean): boolean => {
  if (typeof value === 'boolean') {
    return value;
  }

  if (typeof value === 'string') {
    if (value.toLowerCase() === 'true') {
      return true;
    }
    if (value.toLowerCase() === 'false') {
      return false;
    }
  }

  return fallback;
};

const setStringProperty = <T extends object, K extends keyof T>(
  target: T,
  key: K,
  value: unknown
) => {
  const stringValue = readString(value);
  if (stringValue) {
    target[key] = stringValue as T[K];
  }
};

const setBooleanProperty = <T extends object, K extends keyof T>(
  target: T,
  key: K,
  value: unknown
) => {
  if (typeof value === 'boolean') {
    target[key] = value as T[K];
  }
};

const setParam = (
  params: URLSearchParams,
  key: string,
  value: string | undefined
) => {
  if (value && value.trim().length > 0) {
    params.set(key, value.trim());
  }
};

const setNumberParam = (
  params: URLSearchParams,
  key: string,
  value: number
) => {
  if (Number.isFinite(value)) {
    params.set(key, String(value));
  }
};
