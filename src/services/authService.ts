/**
 * authService.ts
 *
 * Typed API calls for authentication endpoints.
 * JWT token is stored in localStorage under TOKEN_KEY.
 * All authenticated requests must include: Authorization: Bearer <token>
 */

import axios from "axios";
import { API_BASE_URL, TOKEN_KEY } from "../constants/config";
import type {
  AuthResponse,
  LoginRequest,
  RegisterRequest,
  User,
} from "../types/user";

// ---------------------------------------------------------------------------
// Axios instance — base URL pre-configured, no credentials hardcoded.
// ---------------------------------------------------------------------------
const api = axios.create({ baseURL: API_BASE_URL });

// Attach the JWT token to every outgoing request automatically.
api.interceptors.request.use((config) => {
  const token = authService.getToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

// Handle 401 Unauthorized responses: clear the stored token and redirect.
api.interceptors.response.use(
  (response) => response,
  (error: { response?: { status?: number } }) => {
    if (error?.response?.status === 401) {
      removeToken();
      // Redirect to login without triggering a full page reload.
      window.location.href = "/login";
    }
    return Promise.reject(error);
  }
);

// ---------------------------------------------------------------------------
// Token helpers — stored in localStorage, never hardcoded.
// ---------------------------------------------------------------------------
function storeToken(token: string): void {
  localStorage.setItem(TOKEN_KEY, token);
}

function removeToken(): void {
  localStorage.removeItem(TOKEN_KEY);
}

function getToken(): string | null {
  return localStorage.getItem(TOKEN_KEY);
}

function isAuthenticated(): boolean {
  return getToken() !== null;
}

// ---------------------------------------------------------------------------
// Auth API calls
// ---------------------------------------------------------------------------

/**
 * POST /api/auth/register
 * Body: { username, email, password }
 * Returns: AuthResponse (token + user)
 */
async function register(data: RegisterRequest): Promise<AuthResponse> {
  const response = await api.post<AuthResponse>("/auth/register", data);
  storeToken(response.data.token);
  return response.data;
}

/**
 * POST /api/auth/login
 * Body: { email, password }
 * Returns: AuthResponse (token + user)
 */
async function login(data: LoginRequest): Promise<AuthResponse> {
  const response = await api.post<AuthResponse>("/auth/login", data);
  storeToken(response.data.token);
  return response.data;
}

/**
 * GET /api/auth/me
 * Requires: Authorization: Bearer <token>
 * Returns: UserResponse
 */
async function getCurrentUser(): Promise<User> {
  const response = await api.get<User>("/auth/me");
  return response.data;
}

/**
 * Clear stored token and log out locally.
 * No backend logout endpoint currently exists — token is dropped client-side.
 */
function logout(): void {
  removeToken();
}

// ---------------------------------------------------------------------------
// Export
// ---------------------------------------------------------------------------
export const authService = {
  register,
  login,
  getCurrentUser,
  logout,
  getToken,
  removeToken,
  isAuthenticated,
};

// Export the configured axios instance so other services can reuse it.
export { api };
