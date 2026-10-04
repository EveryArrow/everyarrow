import { describe, expect, it } from 'vitest';
import { selectAuthenticatedRootRoute } from './authenticatedRootRoute';

describe('authenticated root route selection', () => {
  it('preserves an explicit internal deep link', () => {
    expect(
      selectAuthenticatedRootRoute({
        isAuthenticated: true,
        redirectTo: '/projects/project-1?node=runs',
        projectsAvailable: true,
      })
    ).toBe('/projects/project-1?node=runs');
  });

  it('chooses Projects before legacy defaults for authenticated users', () => {
    expect(
      selectAuthenticatedRootRoute({
        isAuthenticated: true,
        projectsAvailable: true,
        fallbackCandidates: ['/pipelines'],
      })
    ).toBe('/projects');
  });

  it('rejects external redirects and uses the authenticated project root', () => {
    expect(
      selectAuthenticatedRootRoute({
        isAuthenticated: true,
        redirectTo: 'https://example.invalid/steal',
        projectsAvailable: true,
      })
    ).toBe('/projects');
  });
});
