interface ConsoleConfigurationErrorPageProps {
  text?: string;
  path?: string;
}

const ConsoleConfigurationErrorPage = ({
  text,
  path,
}: ConsoleConfigurationErrorPageProps) => (
  <div className="flex min-h-screen flex-col items-center justify-center bg-red-50 px-6 text-center text-red-950">
    <h1 className="mb-4 text-3xl font-bold">
      Console navigation is misconfigured
    </h1>
    <p className="max-w-2xl text-lg">
      {text || 'This database navigation item has no registered UI handler.'}
    </p>
    {path && <code className="mt-4 rounded bg-red-100 px-3 py-2">{path}</code>}
  </div>
);

export default ConsoleConfigurationErrorPage;
