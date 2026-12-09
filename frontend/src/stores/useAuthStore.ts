import { create } from 'zustand';
import type { UserVO } from '@/types/api';

const STORAGE_KEY = 'meetingUser';

function readStoredUser(): UserVO | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as unknown;
    if (
      parsed &&
      typeof parsed === 'object' &&
      'id' in parsed &&
      'name' in parsed &&
      'role' in parsed &&
      (parsed as UserVO).id != null
    ) {
      return parsed as UserVO;
    }
  } catch {
    // 忽略被篡改或损坏的本地缓存
  }
  localStorage.removeItem(STORAGE_KEY);
  return null;
}

interface AuthState {
  user: UserVO | null;
  setUser: (user: UserVO) => void;
  logout: () => void;
}

export const useAuthStore = create<AuthState>((set) => ({
  user: readStoredUser(),
  setUser: (user) => {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(user));
    set({ user });
  },
  logout: () => {
    localStorage.removeItem(STORAGE_KEY);
    set({ user: null });
  },
}));
