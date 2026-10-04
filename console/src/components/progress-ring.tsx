interface ProgressRingProps {
  value?: number | undefined;
  title: string;
  size?: number;
}

export function ProgressRing({ value, title, size = 280 }: ProgressRingProps) {
  const bounded = Math.max(0, Math.min(100, value ?? 0));
  const displayValue = bounded.toFixed(2);
  const radius = 44;
  const circumference = 2 * Math.PI * radius;

  return (
    <figure
      className="relative grid place-items-center"
      style={{ width: size, height: size }}
    >
      <svg
        viewBox="0 0 100 100"
        role="img"
        aria-label={value === undefined ? title : `${title}: ${displayValue}%`}
        className={value === undefined ? 'animate-spin' : undefined}
      >
        <circle
          cx="50"
          cy="50"
          r={radius}
          fill="none"
          stroke="#e2e8f0"
          strokeWidth="7"
        />
        <circle
          cx="50"
          cy="50"
          r={radius}
          fill="none"
          stroke="#f97316"
          strokeWidth="7"
          strokeLinecap="round"
          strokeDasharray={value === undefined ? `${circumference / 4} ${circumference * 3 / 4}` : circumference}
          strokeDashoffset={circumference * (1 - bounded / 100)}
          transform="rotate(-90 50 50)"
          className="transition-[stroke-dashoffset] duration-300"
        />
      </svg>
      <figcaption className="absolute grid place-items-center text-center">
        <strong className="text-xl text-slate-800">{title}</strong>
        <span className="text-3xl font-semibold text-slate-950">
          {value === undefined ? 'Please wait…' : `${displayValue}%`}
        </span>
      </figcaption>
    </figure>
  );
}
