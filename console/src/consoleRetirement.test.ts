import { describe, expect, it } from 'vitest';
import app from './App.tsx?raw';
import routes from './components/ContentRender/index.tsx?raw';
import backend from './hooks/useBackend.tsx?raw';
import guard from './registration/InstallationStatusGate.tsx?raw';
import builder from './components/TemplatePages/everyarrow/Operations/Builder.tsx?raw';
import operations from './components/TemplatePages/everyarrow/Operations/OperationsHome.tsx?raw';

describe('Console feature retirement', () => {
  it('does not mount retired screens', () => {
    for (const name of ['RegistrationGate', 'EC2StatusPage', 'ServiceDataStoreDemoPage']) expect(app).not.toContain(name);
    for (const name of ['PipelinesMaintenance', 'CompleteOnboarding', 'UpgradePlan', 'component: Models']) expect(routes).not.toContain(name);
  });
  it('keeps activation fail closed and credit errors without retired redirects', () => {
    expect(guard).toContain('!required || registered');
    expect(guard).toContain('Installation activation required');
    expect(backend).not.toContain('/ec2-status');
    expect(backend).not.toContain('buildUpgradePlanUrl');
    expect(backend).toContain('throw mappedError');
  });
  it('reuses canonical navigation editing and gates internal tools by surface', () => {
    expect(builder).toContain('AdminApplications');
    expect(builder).not.toContain('create_console_zone_object');
    expect(operations).toContain("=== 'everyarrow-internal'");
  });
});
