import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it, vi } from 'vitest';
import ProjectConnectionCopyForm from './ProjectConnectionCopyForm';

describe('project connection copy form', () => {
  it('renders empty password inputs without a source protected value', () => {
    const markup = renderToStaticMarkup(
      createElement(ProjectConnectionCopyForm, {
        fields: [{ key: 'password', label: 'Password' }],
        values: {},
        onChange: vi.fn(),
      })
    );

    expect(markup).toContain('type="password"');
    expect(markup).not.toContain('source-password');
  });
});
