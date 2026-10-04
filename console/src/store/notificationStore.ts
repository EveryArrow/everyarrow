import { create } from 'zustand';

type State = {
  notificationList: string[];
};

type Actions = {
  updateNotificationList: (list: string[]) => void;
};

export const useNotificationStore = create<State & Actions>((set) => ({
  notificationList: [],
  updateNotificationList: (list) => set(() => ({ notificationList: list })),
}));
