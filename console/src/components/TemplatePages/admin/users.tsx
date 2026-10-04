import { useImpersonation } from '../../ImpersonationProvider';
import { useState, useEffect } from 'react';
import { useToolbarAction } from '../../../hooks/useToolbarAction';
import { useCustomEventListener } from 'react-custom-events';
import { sendEvent } from '../../../hooks/useBackend';
import { toast } from 'sonner';
import { removeEmptyAndNil } from '../../../utils';
import useUsers from '../../../hooks/useUsers';
import CreatePlatformUserDialog from './CreatePlatformUserDialog';
import { assertServiceSucceeded } from '../../../services/platformUsers';
import User from '../../../models/User';
import {
  isBootstrapPrincipal,
  isUserDeletable,
  selectedUserPolicy,
} from '../../../services/securityUserPolicy';
import { useSecurityUsersStore } from '../../../store/securityUsersStore';
import { confirmAction } from '../../confirm-action';
import { type EveryArrowGridColumn } from '../../EveryArrowGrid';
import { EADataWindow } from '../../EADataWindow';
import EditPlatformUserDialog from './EditPlatformUserDialog';

const columns: EveryArrowGridColumn<User>[] = [
  { field: 'display_name', title: 'Name', minWidth: 180 },
  { field: 'email', title: 'Email', minWidth: 220 },
  { field: 'job_title', title: 'Job Title', minWidth: 170 },
  {
    field: 'is_bootstrap_principal',
    title: 'Policy',
    sortable: false,
    filterable: false,
    width: 120,
    renderCell: (user) =>
      isBootstrapPrincipal(user) ? (
        <span className="inline-flex rounded-full bg-slate-200 px-2 py-1 text-xs font-semibold text-slate-700">
          Required
        </span>
      ) : (
        <span className="text-slate-400">Standard</span>
      ),
  },
  { field: 'created_at', title: 'Created At', type: 'datetime', minWidth: 170 },
  { field: 'updated_at', title: 'Updated At', type: 'datetime', minWidth: 170 },
];

export default function AdminUsers() {
  const impersonation = useImpersonation();
  const {
    data: users = [],
    error,
    mutate,
    isLoading,
    isValidating,
  } = useUsers();
  const [selectedUser, setLocalSelectedUser] = useState<User | null>(null);
  const [createDialogOpen, setCreateDialogOpen] = useState(false);
  const [editDialogOpen, setEditDialogOpen] = useState(false);
  const setSelectedUser = useSecurityUsersStore(
    (state) => state.setSelectedUser
  );

  useEffect(
    () => () => {
      setSelectedUser(null);
    },
    [setSelectedUser]
  );

  // Refresh event listener: revalidate using mutate
  useCustomEventListener('onUsersGridRefresh', () => {
    void refreshUsers();
  });

  useToolbarAction('onUsersGridAdd', () => setCreateDialogOpen(true));
  useToolbarAction(
    'onUsersGridEdit',
    selectedUser ? () => setEditDialogOpen(true) : undefined
  );
  useToolbarAction(
    'onUsersGridDelete',
    isUserDeletable(selectedUser) ? removeSelectedUser : undefined
  );

  const refreshUsers = async () => {
    setLocalSelectedUser(null);
    setSelectedUser(null);
    await mutate();
  };

  const updateSelectedUser = async (
    changes: Pick<User, 'display_name' | 'email' | 'job_title'>
  ) => {
    if (!selectedUser?.principal_id) return;
    try {
      const response = await sendEvent(new AbortController(), {
        type: 'update_principal',
        params: removeEmptyAndNil({
          principal_id: selectedUser.principal_id,
          ...changes,
        }),
      });
      assertServiceSucceeded(response);
      await refreshUsers();
      toast.success('Principal updated.');
    } catch (requestError) {
      const message =
        requestError instanceof Error
          ? requestError.message
          : 'Principal update failed.';
      toast.error(message);
      throw requestError;
    }
  };

  async function removeSelectedUser() {
    if (!selectedUser) {
      toast.warning('Select a principal from the grid.');
      return;
    }
    if (!isUserDeletable(selectedUser)) {
      toast.warning('This required principal cannot be deleted.');
      return;
    }
    if (
      !(await confirmAction(
        `Delete principal ${selectedUser.email ?? selectedUser.display_name ?? ''}?`,
        'Confirm Deletion'
      ))
    ) {
      return;
    }

    try {
      const response = await sendEvent(new AbortController(), {
        type: 'delete_principal',
        params: {
          principal_id: selectedUser.principal_id,
          email: selectedUser.email,
        },
      });
      assertServiceSucceeded(response);
      await refreshUsers();
    } catch (requestError) {
      const message =
        requestError instanceof Error
          ? requestError.message
          : 'Principal removal failed.';
      toast.error(message);
      try {
        await mutate();
      } catch (refreshError) {
        toast.error(
          refreshError instanceof Error
            ? refreshError.message
            : 'Principals could not be refreshed.'
        );
      }
    }
  }

  return (
    <div className="p-6 space-y-6">
      <div>
        <div>
          <h1 className="text-2xl font-semibold text-slate-900">Principals</h1>
          <p className="mt-1 text-sm text-slate-500">
            Create human principals, then grant access from Access Assignments.
          </p>
        </div>
      </div>

      {impersonation?.view.phase === 'ready' &&
        impersonation.view.status?.status === 'none' &&
        impersonation.view.status.can_start && (
          <button
            type="button"
            className="rounded border border-slate-500 px-3 py-2"
            disabled={
              !selectedUser?.principal_id ||
              selectedUser.principal_id ===
                impersonation.view.status.administrator.principal_id
            }
            onClick={() => {
              if (selectedUser?.principal_id)
                void impersonation.start(
                  selectedUser.principal_id,
                  selectedUser.display_name ?? selectedUser.principal_id
                );
            }}
          >
            Act as user
          </button>
        )}
      <div className="bg-white shadow-md rounded-lg">
        <EADataWindow
          ariaLabel="Principals"
          data={users}
          columns={columns}
          getRowId={(user) => user.principal_id ?? user.email ?? ''}
          selection="single"
          pagination={{ pageSize: 10, pageSizes: [5, 10, 20] }}
          responsive="scroll"
          minimumHeight={320}
          loading={isLoading || isValidating}
          error={error?.message}
          onSelectionChange={(rows) => {
            const user = rows[0] ?? null;
            setLocalSelectedUser(user);
            setSelectedUser(selectedUserPolicy(user));
          }}
          onRowOpen={(user) => {
            setLocalSelectedUser(user);
            setSelectedUser(selectedUserPolicy(user));
            setEditDialogOpen(true);
          }}
        />
      </div>

      <CreatePlatformUserDialog
        open={createDialogOpen}
        existingUsers={users}
        onOpenChange={setCreateDialogOpen}
        onCreated={mutate}
      />
      <EditPlatformUserDialog
        open={editDialogOpen}
        user={selectedUser}
        onOpenChange={setEditDialogOpen}
        onSave={updateSelectedUser}
      />
    </div>
  );
}
