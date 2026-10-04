import { useState } from 'react';
import {
  Bar,
  BarChart,
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  type TooltipProps,
  XAxis,
  YAxis,
} from 'recharts';

export type MetricRow = Record<string, string | number | null | undefined>;

export interface MetricTooltipPayloadEntry {
  dataKey?: string | number;
  name?: string | number;
  value?: string | number | null | undefined;
  color?: string;
}

export function metricTooltipEntry(
  payload: readonly MetricTooltipPayloadEntry[] | undefined,
  hoveredSeries: string | null
): MetricTooltipPayloadEntry | null {
  if (!hoveredSeries) return null;
  const entry = payload?.find(
    (candidate) =>
      String(candidate.dataKey ?? candidate.name ?? '') === hoveredSeries
  );
  if (!entry) return null;

  return {
    name: entry.name ?? entry.dataKey ?? hoveredSeries,
    value: entry.value,
  };
}

function MetricLineTooltip({
  active,
  payload,
  hoveredSeries,
}: {
  active?: boolean | undefined;
  payload?: readonly MetricTooltipPayloadEntry[] | undefined;
  hoveredSeries: string | null;
}) {
  const entry = active ? metricTooltipEntry(payload, hoveredSeries) : null;
  if (!entry) return null;

  return (
    <div className="rounded-md border border-slate-200 bg-white px-3 py-2 text-sm shadow-lg">
      <div className="font-semibold text-slate-800">
        {String(entry.name ?? entry.dataKey ?? hoveredSeries)}
      </div>
      <div className="text-slate-600">{String(entry.value ?? '')}</div>
    </div>
  );
}

const shortLabel = (value: unknown) => {
  const text = String(value ?? '');
  return text.length > 12 ? `${text.slice(0, 12)}…` : text;
};

export function MetricBarChart({
  title,
  rows,
  valueField,
  color,
}: {
  title: string;
  rows: MetricRow[];
  valueField: string;
  color: string;
}) {
  return (
    <section className="h-80 rounded-lg bg-white p-4 shadow">
      <h2 className="mb-2 text-center font-semibold text-slate-800">{title}</h2>
      <ResponsiveContainer width="100%" height="90%">
        <BarChart data={rows} margin={{ bottom: 45 }}>
          <CartesianGrid strokeDasharray="3 3" />
          <XAxis
            dataKey="name"
            angle={-45}
            textAnchor="end"
            interval={0}
            tickFormatter={shortLabel}
          />
          <YAxis allowDecimals={valueField !== 'count'} />
          <Tooltip />
          <Bar dataKey={valueField} fill={color} />
        </BarChart>
      </ResponsiveContainer>
    </section>
  );
}

export function MetricLineChart({
  title,
  rows,
  valueField,
  seriesField = 'name',
}: {
  title: string;
  rows: MetricRow[];
  valueField: string;
  seriesField?: string;
}) {
  const [hoveredSeries, setHoveredSeries] = useState<string | null>(null);
  const series = Array.from(
    new Set(rows.map((row) => String(row[seriesField] ?? 'Value')))
  );
  const colors = [
    '#0ea5e9',
    '#f97316',
    '#22c55e',
    '#a855f7',
    '#eab308',
    '#ef4444',
  ];
  const dates = Array.from(new Set(rows.map((row) => String(row.date ?? ''))));
  const chartRows = dates.map((date) => {
    const point: MetricRow = { date };
    rows
      .filter((row) => String(row.date ?? '') === date)
      .forEach((row) => {
        point[String(row[seriesField] ?? 'Value')] = row[valueField];
      });
    return point;
  });

  return (
    <section className="min-h-[28rem] rounded-lg bg-white p-4 shadow">
      <h2 className="mb-2 text-center font-semibold text-slate-800">{title}</h2>
      <div
        className="mb-3 flex flex-wrap justify-center gap-x-4 gap-y-1 border-b border-slate-100 pb-3 text-xs"
        aria-label={`${title} series`}
      >
        {series.map((name, index) => (
          <span key={name} className="inline-flex items-center gap-1.5">
            <span
              className="h-2.5 w-2.5 rounded-full"
              style={{ backgroundColor: colors[index % colors.length] }}
            />
            <span className="max-w-56 truncate" title={name}>
              {name}
            </span>
          </span>
        ))}
      </div>
      <div className="h-80">
        <ResponsiveContainer width="100%" height="100%">
          <LineChart
            data={chartRows}
            margin={{ bottom: 38, left: 8, right: 16 }}
          >
            <CartesianGrid strokeDasharray="3 3" />
            <XAxis
              dataKey="date"
              angle={-35}
              textAnchor="end"
              tickFormatter={shortLabel}
            />
            <YAxis />
            <Tooltip<number, string>
              cursor={false}
              content={(props: TooltipProps<number, string>) => (
                <MetricLineTooltip
                  active={props.active}
                  payload={props.payload as
                    | readonly MetricTooltipPayloadEntry[]
                    | undefined}
                  hoveredSeries={hoveredSeries}
                />
              )}
            />
            {series.map((name, index) => (
              <Line
                key={name}
                type="monotone"
                dataKey={name}
                stroke={colors[index % colors.length]}
                strokeWidth={3}
                connectNulls
                onMouseEnter={() => setHoveredSeries(name)}
                onMouseLeave={() => setHoveredSeries(null)}
              />
            ))}
          </LineChart>
        </ResponsiveContainer>
      </div>
    </section>
  );
}
