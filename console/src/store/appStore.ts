import { create } from 'zustand';
import { ConsoleZoneObjectModel } from '../models/ConsoleZoneObjectModel';

type State = {
  currentSelectBoxApp: string;
  selectedFirstNav: ConsoleZoneObjectModel;
  selectedSecondNav: ConsoleZoneObjectModel;
};

type Actions = {
  updateCurrentSelectBoxApp: (app: string) => void;
  updateSelectedFirstNav: (item: ConsoleZoneObjectModel) => void;
  updateSelectedSecondNav: (item: ConsoleZoneObjectModel) => void;
};

export const useAppStore = create<State & Actions>((set) => ({
  currentSelectBoxApp: '',
  selectedFirstNav: {},
  selectedSecondNav: {},
  updateCurrentSelectBoxApp: (item) =>
    set(() => ({ currentSelectBoxApp: item })),
  updateSelectedFirstNav: (item) => set(() => ({ selectedFirstNav: item })),
  updateSelectedSecondNav: (item) => set(() => ({ selectedSecondNav: item })),
}));
