interface StatisticsProps {
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  statistics: { key: string; value: any }[];
}

const Statistics = ({ statistics }: StatisticsProps) => {
  return (
    <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
      {statistics.map((stat, index) => (
        <div
          key={index}
          className="flex min-h-24 flex-col items-center justify-center rounded-lg bg-white p-3 shadow-md transition-shadow duration-300 hover:shadow-lg"
        >
          <div className="text-center text-xs font-medium text-gray-500">
            {stat.key}
          </div>
          <div className="mt-1 text-xl font-bold text-gray-800">
            {stat.value}
          </div>
        </div>
      ))}
    </div>
  );
};

export default Statistics;
