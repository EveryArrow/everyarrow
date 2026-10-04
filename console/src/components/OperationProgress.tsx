import { useEffect, useState } from 'react';

/** Unmeasured connector work: show activity and elapsed time, never invented percentages. */
export default function OperationProgress({ message }: { message: string }) {
  const [seconds, setSeconds] = useState(0);
  useEffect(() => {
    const started = Date.now();
    const timer = window.setInterval(() => setSeconds(Math.floor((Date.now() - started) / 1000)), 1000);
    return () => window.clearInterval(timer);
  }, []);
  return <div role="status" className="flex flex-col items-center gap-4 py-10">
    <div aria-hidden="true" className="h-16 w-16 animate-spin rounded-full border-4 border-gray-200 border-t-orange-500" />
    <p>{message}</p>
    <p className="text-sm text-gray-600">Elapsed: {seconds}s</p>
  </div>;
}
