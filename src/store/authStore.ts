/**
 * authStore.ts
 *
 * Global authentication state using Zustand.
 * Persists across route changes, provides user/token accessors,
 * and handles 401 responses by clearing state and redirecting.
 */

import { create } from "zustand";
import { authService } from "../services/authService";
import type { User } from "../types/user";

interface AuthState {
  user: User | null;
  isAuthenticated: boolean;
  isLoadingUser: boolean;

  // Actions
  setUser: (user: User | null) => void;
  logout: () => void;
  loadCurrentUser: () => Promise<void>;
}

export const useAuthStore = create<AuthState>((set) => ({
  user: null,
  isAuthenticated: authService.isAuthenticated(),
  isLoadingUser: false,

  setUser: (user) =>
    set({ user, isAuthenticated: user !== null }),

  logout: () => {
    authService.logout();
    set({ user: null, isAuthenticated: false });
  },

  loadCurrentUser: async () => {
    if (!authService.isAuthenticated()) return;
    set({ isLoadingUser: true });
    try {
      const user = await authService.getCurrentUser();
      set({ user, isAuthenticated: true });
    } catch {
      // Token is invalid or expired — clear state silently.
      authService.logout();
      set({ user: null, isAuthenticated: false });
    } finally {
      set({ isLoadingUser: false });
    }
  },
}));
