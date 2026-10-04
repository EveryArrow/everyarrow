import { renderToStaticMarkup } from 'react-dom/server';
import { beforeEach, describe, expect, it } from 'vitest';
import { usePerchStore } from '../../store/perchStore';
import PerchFailuresOnlyToggle from './PerchFailuresOnlyToggle';

describe('PerchFailuresOnlyToggle', () => {
  beforeEach(() => usePerchStore.getState().updateFailuresOnly(false));

  it('renders the metadata toolbar control from shared Perch state', () => {
    expect(renderToStaticMarkup(<PerchFailuresOnlyToggle />)).toContain(
      'Failures only'
    );
  });
});
