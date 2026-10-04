import { describe, expect, it } from 'vitest';
import {
  buildUpgradePlanUrl,
  creditDenialFromSearchParams,
  normalizeExecutionCreditStatus,
  normalizeExecutionUsageSummary,
} from './ExecutionCredits';

describe('ExecutionCredits', () => {
  it('maps an active local credit status response', () => {
    const status = normalizeExecutionCreditStatus({
      body: {
        mode: 'local',
        ledgerAvailable: true,
        enforcementActive: true,
        license: {
          id: 'license-1',
          license_type: 'local_trial',
          status: 'active',
        },
        credits: {
          total: 500,
          reserved: 3,
          consumed: 10,
          available: 487,
        },
        upgrade: {
          required: false,
        },
      },
    });

    expect(status.mode).toBe('local');
    expect(status.enforcementActive).toBe(true);
    expect(status.ledgerAvailable).toBe(true);
    expect(status.license?.licenseType).toBe('local_trial');
    expect(status.credits.available).toBe(487);
    expect(status.upgrade.required).toBe(false);
  });

  it('maps ledger unavailable status as an upgrade-aware degraded state', () => {
    const status = normalizeExecutionCreditStatus({
      mode: 'local',
      ledgerAvailable: false,
      enforcementActive: true,
      reason: 'LEDGER_UNAVAILABLE',
      message: 'Finance ledger unavailable',
      creditsAvailable: 0,
    });

    expect(status.ledgerAvailable).toBe(false);
    expect(status.reason).toBe('LEDGER_UNAVAILABLE');
    expect(status.message).toBe('Finance ledger unavailable');
    expect(status.credits.available).toBe(0);
  });

  it('maps usage summary totals and grouped usage', () => {
    const summary = normalizeExecutionUsageSummary({
      data: {
        licenseId: 'license-1',
        totalEvents: 2,
        creditsCharged: 11,
        rowsRead: 1000,
        rowsWritten: 900,
        succeeded: 1,
        failed: 1,
        byExecutionType: [
          {
            execution_type: 'REST_SERVICE_CALL',
            event_count: 1,
            credits_charged: 1,
          },
        ],
        byServiceType: [
          {
            service_type: 'demo.execute',
            event_count: 2,
            credits_charged: 11,
          },
        ],
      },
    });

    expect(summary.licenseId).toBe('license-1');
    expect(summary.totalEvents).toBe(2);
    expect(summary.creditsCharged).toBe(11);
    expect(summary.byExecutionType[0]?.executionType).toBe('REST_SERVICE_CALL');
    expect(summary.byServiceType[0]?.serviceType).toBe('demo.execute');
  });

  it('builds and reads upgrade plan query context', () => {
    const url = buildUpgradePlanUrl(
      {
        reason: 'CREDITS_EXHAUSTED',
        creditsRequired: 10,
        creditsAvailable: 2,
        correlationId: 'corr-1',
        message: 'Upgrade required',
      },
      '/pipelines'
    );
    const parsed = creditDenialFromSearchParams(
      new URLSearchParams(url.split('?')[1])
    );

    expect(url).toContain('/upgrade-plan?');
    expect(parsed?.reason).toBe('CREDITS_EXHAUSTED');
    expect(parsed?.creditsRequired).toBe(10);
    expect(parsed?.creditsAvailable).toBe(2);
    expect(parsed?.correlationId).toBe('corr-1');
  });
});
