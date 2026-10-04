import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it, vi } from 'vitest';
import ProjectWorkspaceTabs from './ProjectWorkspaceTabs';
import { projectArchiveConfirmation } from '../../../../projects/projectPolicy';

describe('project workspace components', () => {
  it('renders a typed accessible tab strip with one active tab', () => {
    const markup = renderToStaticMarkup(
      <ProjectWorkspaceTabs
        tabs={[
          { id: 'overview', label: 'Overview' },
          { id: 'connections', label: 'Connections' },
        ]}
        activeTabId="connections"
        onSelect={vi.fn()}
      >
        <p>Connection content</p>
      </ProjectWorkspaceTabs>
    );

    expect(markup).toContain('role="tablist"');
    expect(markup).toContain('aria-selected="true"');
    expect(markup).toContain('Connection content');
  });

  it('makes archive retention explicit in the confirmation', () => {
    const copy = projectArchiveConfirmation({
      id: 'project-1',
      customer_id: 'customer-1',
      name: 'Payments',
      status: 'ACTIVE',
      is_default: false,
      created_at: '2026-08-04T00:00:00Z',
      updated_at: '2026-08-04T00:00:00Z',
    });

    expect(copy).toContain('Archive Payments?');
    expect(copy).toContain('resources and audit history will be retained');
  });
});
