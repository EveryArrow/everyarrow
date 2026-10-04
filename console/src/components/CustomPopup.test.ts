import { describe, expect, it } from 'vitest';
import { calculatePopupCoordinates } from './CustomPopup';

describe('CustomPopup positioning', () => {
  it('anchors below the target and centers the popup', () => {
    expect(
      calculatePopupCoordinates(
        { top: 100, left: 400, width: 40, height: 32 },
        { width: 200, height: 120 },
        { width: 1000, height: 800 },
        'bottom'
      )
    ).toEqual({ top: 140, left: 320 });
  });

  it('clamps the popup inside the left edge of the viewport', () => {
    expect(
      calculatePopupCoordinates(
        { top: 100, left: 0, width: 32, height: 32 },
        { width: 400, height: 120 },
        { width: 1000, height: 800 },
        'bottom'
      )
    ).toEqual({ top: 140, left: 12 });
  });

  it('opens above the target when there is not enough room below it', () => {
    expect(
      calculatePopupCoordinates(
        { top: 700, left: 400, width: 40, height: 32 },
        { width: 200, height: 160 },
        { width: 1000, height: 800 },
        'bottom'
      )
    ).toEqual({ top: 532, left: 320 });
  });
});
