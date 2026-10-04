import { create } from 'zustand';

type State = {
  isDevMode: boolean;
  isBuilder: boolean;
};

type Actions = {
  updateDevMode: (mode: boolean) => void;
  updateIsBuilder: (mode: boolean) => void;
};

export const useDevModeStore = create<State & Actions>((set) => ({
  isDevMode: true,
  isBuilder: false,
  updateDevMode: (mode) => set(() => ({ isDevMode: mode })),
  updateIsBuilder: (mode) => set(() => ({ isBuilder: mode })),
}));
