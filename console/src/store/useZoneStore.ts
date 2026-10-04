import { create } from 'zustand';

interface LayoutConfig {
  hasNav1: boolean;
  hasNav2: boolean;
  hasToolbar: boolean;
  hasFooter: boolean;
}

type State = {
  layoutConfig: LayoutConfig;
  isPageLoaded: boolean;
};

type Actions = {
  updateLayoutConfig: (newConfig: LayoutConfig) => void;
  updateIsPageLoaded: (val: boolean) => void;
};

export const useZoneStore = create<State & Actions>((set) => ({
  layoutConfig: {
    hasNav1: false,
    hasNav2: false,
    hasToolbar: false,
    hasFooter: false,
  },
  isPageLoaded: false,
  updateLayoutConfig: (newConfig) =>
    set((state) => ({
      layoutConfig: {
        ...state.layoutConfig,
        ...newConfig,
      },
    })),
  updateIsPageLoaded: (val) =>
    set(() => ({
      isPageLoaded: val,
    })),
}));
