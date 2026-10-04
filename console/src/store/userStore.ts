import { create } from 'zustand';
import User from '../models/User';

type State = {
  userInfo: User;
  hasOnboarded: boolean;
};

type Actions = {
  updateUser: (user: User) => void;
  setOnboarded: (onboarded: boolean) => void;
};

export const useUserStore = create<State & Actions>((set) => ({
  userInfo: {},
  hasOnboarded: false,
  updateUser: (user: User) => set(() => ({ userInfo: user })),
  setOnboarded: (onboarded: boolean) =>
    set(() => ({ hasOnboarded: onboarded })),
}));
