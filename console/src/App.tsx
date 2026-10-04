import { useEffect, useState } from 'react';
import {
  BrowserRouter as Router,
  Navigate,
  Route,
  Routes,
} from 'react-router-dom';
import { Toaster } from 'sonner';
import Console from './pages/Console';
import Error404Page from './components/Error404Page';
import Error500Page from './components/Error500Page';
import Loader from './components/Loader';
import InstallationStatusGate from './registration/InstallationStatusGate';

function App() {
  const [isLoaded, setIsLoaded] = useState<boolean>(false);

  useEffect(() => {
    setIsLoaded(true);
  }, []);

  if (!isLoaded) {
    return <Loader />;
  }

  return (
    <>
      <Toaster richColors position="top-center" duration={3000} />
      <InstallationStatusGate>
        <Router>
          <Routes>
            <Route path="/" element={<Console />} />
            <Route path="/404" element={<Error404Page />} />
            <Route path="/500" element={<Error500Page />} />
            <Route
              path="/dashboard"
              element={<Navigate replace to="/pipelines" />}
            />
            <Route
              path="/dittoe/dashboard"
              element={<Navigate replace to="/pipelines" />}
            />
            <Route path="/:firstNav" element={<Console />} />
            <Route path="/:firstNav/:secondNav" element={<Console />} />
            <Route path="*" element={<Error404Page />} />
            {/* Catch-all route for unmatched paths */}
          </Routes>
        </Router>
      </InstallationStatusGate>
    </>
  );
}

export default App;
