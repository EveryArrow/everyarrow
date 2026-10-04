import type { ReactNode } from 'react';
import { ProgressRing } from './progress-ring';

export default function OrchestrationProgressView({ title, message, value, children }: {
  title: string;
  message: string;
  value?: number | undefined;
  children?: ReactNode;
}) {
  return (
    <div className="flex min-h-full flex-col items-center justify-center space-y-4 p-6" role="status">
      <ProgressRing value={value} title={title} size={320} />
      <p className="text-sm text-gray-700 text-center">{message}</p>
      {children}
    </div>
  );
}
