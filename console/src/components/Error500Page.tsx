const Error500Page = () => {
  return (
    <div className="flex flex-col items-center justify-center min-h-screen bg-red-100 text-gray-800">
      <h1 className="text-4xl font-bold mb-4">500 - Internal Server Error</h1>
      <p className="text-lg">Sorry, something went wrong.</p>
    </div>
  );
};

export default Error500Page;
