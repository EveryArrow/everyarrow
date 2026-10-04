import { create } from 'zustand';
import { SelectedUserPolicy } from '../services/securityUserPolicy';

type SecurityUsersState = {
  selectedUser: SelectedUserPolicy | null;
  setSelectedUser: (selection: SelectedUserPolicy | null) => void;
};

export const useSecurityUsersStore = create<SecurityUsersState>((set) => ({
  selectedUser: null,
  setSelectedUser: (selectedUser) => set({ selectedUser }),
}));
