import { describe, expect, it } from 'vitest';
import { claimRouteForTracking } from './routeTracking';

describe('RouteTracker', () => {
  it('does not claim a route that is already tracked', () => {
    expect(claimRouteForTracking('/projects', '/projects')).toBeNull();
  });

  it('preserves the prior route when claiming a distinct route', () => {
    expect(claimRouteForTracking('/projects', '/foundry?view=new')).toEqual({
      currentUrl: '/foundry?view=new',
      previousUrl: '/projects',
    });
  });
});
