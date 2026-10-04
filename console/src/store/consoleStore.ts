import { create } from 'zustand';
import { ConsoleModel } from '../models/ConsoleModel';
import { ConsoleDetailsModel } from '../models/ConsoleDetailsModel';
import { ConsoleZoneModel } from '../models/ConsoleZoneModel';

type State = {
  consoleId: string;
  consoleUrl: string;
  consoleInfo: ConsoleModel;
  consoleMetadata: ConsoleDetailsModel;
  userCMD: ConsoleDetailsModel;
  userCMDLoaded: boolean;
};

type Actions = {
  updateConsoleId: (id: string) => void;
  updateConsoleUrl: (url: string) => void;
  updateConsole: (console: ConsoleModel) => void;
  updateConsoleMetadata: (data: ConsoleDetailsModel) => void;
  updateUserCMD: (
    data: ConsoleDetailsModel | ConsoleZoneModel[] | string | null
  ) => void;
};

export const normalizeUserCMD = (
  data: ConsoleDetailsModel | ConsoleZoneModel[] | string | null
): ConsoleDetailsModel => {
  const parsed = typeof data === 'string' ? JSON.parse(data) : data;

  if (Array.isArray(parsed)) {
    return { zones: parsed };
  }

  return parsed ?? {};
};

export const useConsoleStore = create<State & Actions>((set) => ({
  consoleId: '',
  consoleUrl: '',
  consoleInfo: {},
  consoleMetadata: {},
  userCMD: {},
  userCMDLoaded: false,
  updateConsoleId: (id) => set(() => ({ consoleId: id })),
  updateConsoleUrl: (url) => set(() => ({ consoleUrl: url })),
  updateConsole: (console) => set(() => ({ consoleInfo: console })),
  updateConsoleMetadata: (data) =>
    set(() => ({
      consoleMetadata:
        data != null && typeof data === 'string' ? JSON.parse(data) : data,
    })),
  updateUserCMD: (data) =>
    set(() => ({
      userCMD: normalizeUserCMD(data),
      userCMDLoaded: true,
    })),
}));

export const useUserCMDFetched = (): boolean => {
  return useConsoleStore((state) => state.userCMDLoaded);
};
