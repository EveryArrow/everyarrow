import React, { useEffect, useState } from 'react';
import { ProgressRing } from './progress-ring';

interface CircularProgressGaugeProps {
  message?: string;
  maxProgress?: number;
  title?: string;
}

const CircularProgressGauge: React.FC<CircularProgressGaugeProps> = ({
  message = 'Loading resources...',
  maxProgress = 95,
  title = 'Loading',
}) => {
  const [progress, setProgress] = useState(0);

  useEffect(() => {
    // Start with a quick initial jump
    const initialTimeout = setTimeout(() => {
      setProgress(15);
    }, 100);

    // Then gradually increase with progressively slower intervals
    const interval = setInterval(() => {
      setProgress((prev) => {
        if (prev >= maxProgress) {
          clearInterval(interval);
          return maxProgress;
        }

        // Calculate increment based on current progress
        // Before 60%: normal speed (1-5%)
        // After 60%: progressively slower as we approach 95%
        let increment;
        if (prev < 60) {
          increment = Math.random() * 4 + 1; // 1-5%
        } else {
          // Slow down progressively: the closer to 95%, the smaller the increment
          const remainingProgress = maxProgress - prev;
          const slowdownFactor = remainingProgress / (maxProgress - 60);
          increment = Math.random() * 2 * slowdownFactor + 0.5; // Gets smaller as we approach 95%
        }
        
        const newProgress = Math.min(prev + increment, maxProgress);
        return newProgress;
      });
    }, 300 + Math.random() * 400); // Random interval between 300-700ms

    return () => {
      clearTimeout(initialTimeout);
      clearInterval(interval);
    };
  }, [maxProgress]);

  return (
    <div className="flex flex-col items-center justify-center space-y-4 py-10">
      <ProgressRing value={progress} title={title} size={320} />
      <div className="text-center">
        <div className="text-sm text-gray-600 max-w-md animate-pulse">{message}</div>
      </div>
    </div>
  );
};

export default CircularProgressGauge;
