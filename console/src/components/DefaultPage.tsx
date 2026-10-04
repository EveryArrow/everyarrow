const DefaultPage = ({ text }: { text?: string }) => {
  return (
    <div className="flex flex-col items-center justify-center min-h-screen bg-gray-50 text-gray-800 p-8">
      <img src="/images/logo.svg" alt="Company Logo" className="w-48 mb-6" />
      <h1 className="text-3xl font-bold mb-4">Welcome to EveryArrow Console</h1>
      <p className="text-lg text-center">{text}</p>
    </div>
  );
};

export default DefaultPage;
