import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { resolveCurrentPath, useCurrentPath } from './useCurrentPath';

function CurrentPathProbe() {
  return <span>{useCurrentPath()}</span>;
}

describe('current Console feature path', () => {
  it('keeps a project resource deep link on the Projects feature', () => {
    const markup = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/projects/project-1']}>
        <Routes>
          <Route path="/:firstNav/:secondNav" element={<CurrentPathProbe />} />
        </Routes>
      </MemoryRouter>
    );

    expect(markup).toContain('projects');
    expect(markup).not.toContain('project-1');
  });

  it('preserves existing leaf-route selection outside Projects', () => {
    expect(resolveCurrentPath('/security/users', 'security')).toBe('users');
    expect(resolveCurrentPath('/', undefined)).toBe('/');
  });
});
