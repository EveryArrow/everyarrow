import User from '../models/User';

export type SelectedUserPolicy = {
  principalId: string;
  isBootstrapPrincipal: boolean;
  isDeletable: boolean;
};

export const isBootstrapPrincipal = (user?: User | null): boolean =>
  user?.is_bootstrap_principal === true;

export const isUserDeletable = (user?: User | null): boolean =>
  user?.is_deletable === true && !isBootstrapPrincipal(user);

export const selectedUserPolicy = (
  user?: User | null
): SelectedUserPolicy | null => {
  if (!user?.principal_id) {
    return null;
  }

  return {
    principalId: user.principal_id,
    isBootstrapPrincipal: isBootstrapPrincipal(user),
    isDeletable: isUserDeletable(user),
  };
};

export const canDeleteUserRow = (options: {
  row?: { data?: User };
}): boolean => isUserDeletable(options.row?.data);

export const isSecurityDeleteDisabled = (
  view: string,
  selection: SelectedUserPolicy | null
): boolean => view === 'users' && selection?.isDeletable !== true;
