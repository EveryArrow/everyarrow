import React, { useEffect } from 'react';
import { toast } from 'sonner';
import _ from 'lodash';
import Loader from './Loader';
import { useUserStore } from '../store/userStore';
import { useUserCMDFetched } from '../store/consoleStore';
import Error500Page from './Error500Page';
import { useAuthProvider } from '../hooks/useAuthProvider';
import { useAuth } from './AuthProvider';

interface AuthProtectedProps {
  children: React.ReactNode;
}

export default function AuthProtected({ children }: AuthProtectedProps) {
  const {
    isAuthenticated,
    user,
    error: authError,
  } = useAuthProvider();
  const { isInterceptorReady } = useAuth();

  const userInfo = useUserStore((state) => state.userInfo);
  const updateUser = useUserStore((state) => state.updateUser);
  const userCMDFetched = useUserCMDFetched();

  useEffect(() => {
    if (user && !userInfo.email && !userInfo.principal_id && !_.isEqual(user, userInfo)) {
      updateUser(user);
    }
  }, [user, userInfo, updateUser]);


  if (authError) {
    if (authError) {
      toast.error(authError.message);
    }

    return <Error500Page />;
  }

  if (!isAuthenticated || !isInterceptorReady || !userCMDFetched) {
    return <Loader />;
  }

  return <>{children}</>;
}
