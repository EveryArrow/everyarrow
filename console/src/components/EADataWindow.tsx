import { forwardRef, useEffect, useMemo, useRef, useState } from 'react';
import {
  EveryArrowGrid,
  type EveryArrowGridHandle,
  type EveryArrowGridPagination,
  type EveryArrowGridProps,
} from './EveryArrowGrid';

const DEFAULT_HEADER_HEIGHT = 76;
const DEFAULT_ROW_HEIGHT = 44;
const DEFAULT_FOOTER_HEIGHT = 54;

export interface EADataWindowLayout {
  height: number;
  pageSize: number;
  showPagination: boolean;
}

export interface EADataWindowProps<T extends object> extends Omit<
  EveryArrowGridProps<T>,
  'height' | 'pagination'
> {
  height?: number | string;
  fillViewport?: boolean;
  minimumHeight?: number;
  bottomGutter?: number;
  pagination?: EveryArrowGridPagination | false;
  onFillSizeChange?: ((rowCount: number) => void) | undefined;
}

interface LayoutMeasurements {
  viewportHeight: number;
  top: number;
  bottomGutter: number;
  minimumHeight: number;
  headerHeight: number;
  rowHeight: number;
  footerHeight: number;
  rowCount: number;
  maximumPageSize?: number;
}

export function calculateEADataWindowLayout({
  viewportHeight,
  top,
  bottomGutter,
  minimumHeight,
  headerHeight,
  rowHeight,
  footerHeight,
  rowCount,
  maximumPageSize = Number.MAX_SAFE_INTEGER,
}: LayoutMeasurements): EADataWindowLayout {
  const height = Math.max(
    minimumHeight,
    Math.floor(viewportHeight - top - bottomGutter)
  );
  const safeRowHeight = Math.max(1, rowHeight);
  const rowsWithoutFooter = Math.max(
    1,
    Math.floor((height - headerHeight) / safeRowHeight)
  );
  const showPagination = rowCount > rowsWithoutFooter;
  const availableRowHeight =
    height - headerHeight - (showPagination ? footerHeight : 0);
  const pageSize = Math.max(
    1,
    Math.min(maximumPageSize, Math.floor(availableRowHeight / safeRowHeight))
  );

  return { height, pageSize, showPagination };
}

export const EADataWindow = forwardRef(function EADataWindow<T extends object>(
  {
    fillViewport = true,
    minimumHeight = 280,
    bottomGutter = 24,
    height,
    pagination = { pageSize: 50, pageSizes: [10, 25, 50, 100] },
    data,
    className,
    onFillSizeChange,
    ...gridProps
  }: EADataWindowProps<T>,
  forwardedRef: React.ForwardedRef<EveryArrowGridHandle>
) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const [layout, setLayout] = useState<EADataWindowLayout | null>(null);
  const localPaginationEnabled = pagination !== false;
  const fillSize = layout?.pageSize;

  useEffect(() => {
    if (!fillViewport || height !== undefined) return undefined;
    const container = containerRef.current;
    if (!container) return undefined;

    let frame = 0;
    const measure = () => {
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(() => {
        const header =
          container.querySelector<HTMLElement>('.tabulator-header');
        const row = container.querySelector<HTMLElement>('.tabulator-row');
        const footer =
          container.querySelector<HTMLElement>('.tabulator-footer');
        const next = calculateEADataWindowLayout({
          viewportHeight: window.innerHeight,
          top: container.getBoundingClientRect().top,
          bottomGutter,
          minimumHeight,
          headerHeight:
            header?.getBoundingClientRect().height || DEFAULT_HEADER_HEIGHT,
          rowHeight: row?.getBoundingClientRect().height || DEFAULT_ROW_HEIGHT,
          footerHeight:
            localPaginationEnabled ? (footer?.getBoundingClientRect().height || DEFAULT_FOOTER_HEIGHT) : 0,
          rowCount: data.length,
        });
        setLayout((current) =>
          current?.height === next.height &&
          current.pageSize === next.pageSize &&
          current.showPagination === next.showPagination
            ? current
            : next
        );
      });
    };

    measure();
    window.addEventListener('resize', measure);
    const observer = new ResizeObserver(measure);
    observer.observe(container);

    return () => {
      cancelAnimationFrame(frame);
      window.removeEventListener('resize', measure);
      observer.disconnect();
    };
  }, [
    bottomGutter,
    data.length,
    fillViewport,
    height,
    minimumHeight,
    localPaginationEnabled,
  ]);

  useEffect(() => {
    if (fillSize !== undefined) onFillSizeChange?.(fillSize);
  }, [fillSize, onFillSizeChange]);

  const effectivePagination = useMemo(() => {
    if (pagination === false) return false;
    if (!fillViewport || height !== undefined || !layout) return pagination;
    if (!layout.showPagination) return false;
    const pageSizes = [
      ...new Set([layout.pageSize, ...(pagination.pageSizes ?? [])]),
    ]
      .sort((left, right) => left - right);
    return { pageSize: layout.pageSize, pageSizes };
  }, [fillViewport, height, layout, pagination]);

  const showHeaderFilters =
    gridProps.showHeaderFilters ??
    (fillViewport && height === undefined
      ? (layout?.showPagination ?? true)
      : pagination !== false && data.length > pagination.pageSize);

  return (
    <div ref={containerRef} className="min-h-0 w-full">
      <EveryArrowGrid
        {...gridProps}
        ref={forwardedRef}
        className={className}
        data={data}
        height={height ?? (fillViewport ? layout?.height : undefined)}
        pagination={effectivePagination}
        showHeaderFilters={showHeaderFilters}
      />
    </div>
  );
}) as <T extends object>(
  props: EADataWindowProps<T> & {
    ref?: React.ForwardedRef<EveryArrowGridHandle>;
  }
) => React.ReactElement;
