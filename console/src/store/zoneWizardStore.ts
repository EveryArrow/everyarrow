import { create } from 'zustand';

type State = {
  name: string;
  description: string;
  embeddedPath: string;
  itemType: string;
  menuOrder: number;
  uiIcon: string;
  signal: string;
  align: string;
  consoleZoneParent: string;
  requiredFields: { [key: string]: string };
};

type Actions = {
  updateName: (name: string) => void;
  updateDescription: (description: string) => void;
  updateEmbeddedPath: (path: string) => void;
  updateItemType: (type: string) => void;
  updateMenuOrder: (order: number) => void;
  updateUiIcon: (icon: string) => void;
  updateSignal: (signal: string) => void;
  updateAlign: (align: string) => void;
  updateConsoleZoneParent: (id: string) => void;
  updateRequiredFields: (key: string, val: string) => void;
};

export const useZoneWizardStore = create<State & Actions>((set) => ({
  name: '',
  description: '',
  embeddedPath: '',
  itemType: '',
  menuOrder: 1,
  uiIcon: '',
  signal: '',
  align: 'left',
  consoleZoneParent: '',
  requiredFields: {},
  updateName: (name) => set(() => ({ name })),
  updateDescription: (description) => set(() => ({ description })),
  updateEmbeddedPath: (path) => set(() => ({ embeddedPath: path })),
  updateItemType: (type) => set(() => ({ itemType: type })),
  updateMenuOrder: (order) => set(() => ({ menuOrder: order })),
  updateUiIcon: (icon) => set(() => ({ uiIcon: icon })),
  updateSignal: (signal) => set(() => ({ signal })),
  updateAlign: (align) => set(() => ({ align })),
  updateConsoleZoneParent: (id) => set(() => ({ consoleZoneParent: id })),
  updateRequiredFields: (key, val) =>
    set((state) => ({
      requiredFields: {
        ...state.requiredFields,
        [key]: val,
      },
    })),
}));
