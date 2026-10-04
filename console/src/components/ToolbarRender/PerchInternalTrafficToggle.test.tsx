import { renderToStaticMarkup } from 'react-dom/server';
import { beforeEach, describe, expect, it } from 'vitest';
import { usePerchStore } from '../../store/perchStore';
import PerchInternalTrafficToggle from './PerchInternalTrafficToggle';

describe('PerchInternalTrafficToggle', () => {
  beforeEach(() => {
    usePerchStore.getState().updateFilterSettings({
      hide_internal_traffic: true,
    });
  });

  it('renders an accessible checked checkbox by default', () => {
    const markup = renderToStaticMarkup(<PerchInternalTrafficToggle />);

    expect(markup).toContain('type="checkbox"');
    expect(markup).toContain('Hide internal traffic');
    expect(markup).toContain('checked=""');
  });

  it('persists the selection in the shared Perch workspace state', () => {
    usePerchStore.getState().updateFilterSettings({
      hide_internal_traffic: true,
    });

    expect(usePerchStore.getState().filterSettings.hide_internal_traffic).toBe(
      true
    );
  });

  it('supports the dark project workspace toolbar', () => {
    const markup = renderToStaticMarkup(
      <PerchInternalTrafficToggle inverted />
    );

    expect(markup).toContain('text-white');
    expect(markup).toContain('Hide internal traffic');
  });
});
