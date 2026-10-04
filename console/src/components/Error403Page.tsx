const Error403Page = () => {
  return (
    <div className="flex flex-col items-center justify-center min-h-screen bg-amber-50 text-gray-800">
      <h1 className="text-4xl font-bold mb-4">403 - Access Denied</h1>
      <p className="text-lg">
        Your account does not have access to this Console route.
      </p>
    </div>
  );
};

export default Error403Page;
