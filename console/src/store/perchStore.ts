import { create } from 'zustand';
import { FilterSettings } from '../models/Perch';

type State = {
  currentEnv: string;
  environments: string[];
  filterSettings: FilterSettings;
  failuresOnly: boolean;
};

type Actions = {
  updateCurrentEnv: (env: string) => void;
  updateEnvironments: (envs: string[]) => void;
  updateFilterSettings: (settings: Partial<State['filterSettings']>) => void;
  updateFailuresOnly: (failuresOnly: boolean) => void;
};

export const usePerchStore = create<State & Actions>((set) => {
  const now = new Date();
  now.setHours(23, 59, 59, 999);
  const oneMonthAgo = new Date();
  oneMonthAgo.setMonth(now.getMonth() - 1);
  oneMonthAgo.setHours(0, 0, 0, 0);

  return {
    currentEnv: '',
    environments: [],
    filterSettings: {
      environment: null,
      application_name: null,
      system_name: null,
      start_date: oneMonthAgo.toISOString(),
      end_date: now.toISOString(),
      hide_internal_traffic: true,
    },
    failuresOnly: false,
    updateCurrentEnv: (env) => set(() => ({ currentEnv: env })),
    updateEnvironments: (envs) => set(() => ({ environments: envs })),
    updateFilterSettings: (settings) =>
      set((state) => ({
        filterSettings: { ...state.filterSettings, ...settings },
      })),
    updateFailuresOnly: (failuresOnly) => set({ failuresOnly }),
  };
});
