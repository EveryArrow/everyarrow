import { create } from 'zustand';
import { RoleSelectionPolicy } from '../services/roleManagement';

type SecurityRolesState = {
  selectedRole: RoleSelectionPolicy | null;
  setSelectedRole: (selection: RoleSelectionPolicy | null) => void;
};

export const useSecurityRolesStore = create<SecurityRolesState>((set) => ({
  selectedRole: null,
  setSelectedRole: (selectedRole) => set({ selectedRole }),
}));
