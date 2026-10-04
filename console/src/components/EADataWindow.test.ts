import { describe, expect, it } from 'vitest';
import { calculateEADataWindowLayout } from './EADataWindow';

const measurements = {
  viewportHeight: 1000,
  top: 300,
  bottomGutter: 20,
  minimumHeight: 280,
  headerHeight: 80,
  rowHeight: 40,
  footerHeight: 60,
  maximumPageSize: 50,
};

describe('EADataWindow viewport layout', () => {
  it.each([4, 20, 100])('fills space for %i rows without imposing a default page-size cap', (rows) => {
    const { maximumPageSize: _maximumPageSize, ...viewport } = measurements;
    const viewportHeight = viewport.top + viewport.bottomGutter + viewport.headerHeight
      + viewport.footerHeight + rows * viewport.rowHeight;
    expect(calculateEADataWindowLayout({ ...viewport, viewportHeight, rowCount: 1000 }).pageSize)
      .toBe(rows);
  });

  it('uses the remaining viewport height from its actual top position', () => {
    expect(
      calculateEADataWindowLayout({ ...measurements, rowCount: 5 }).height
    ).toBe(680);
  });

  it('does not reserve or show a footer when every row fits', () => {
    expect(
      calculateEADataWindowLayout({ ...measurements, rowCount: 15 })
    ).toEqual({ height: 680, pageSize: 15, showPagination: false });
  });

  it('reserves footer space before calculating a paginated page size', () => {
    expect(
      calculateEADataWindowLayout({ ...measurements, rowCount: 16 })
    ).toEqual({ height: 680, pageSize: 13, showPagination: true });
  });
});
