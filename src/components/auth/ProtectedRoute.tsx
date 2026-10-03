/**
 * ProtectedRoute.tsx
 *
 * Wraps routes that require authentication.
 * Redirects to /login if the user is not authenticated (no valid token).
 * Shows nothing while the current user is being verified.
 */

import { useEffect } from "react";
import { Navigate, Outlet } from "react-router-dom";
import { useAuthStore } from "../../store/authStore";

export default function ProtectedRoute() {
  const { isAuthenticated, isLoadingUser, loadCurrentUser } = useAuthStore();

  // Attempt to verify the stored token against the backend on first mount.
  useEffect(() => {
    if (isAuthenticated) {
      loadCurrentUser();
    }
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  if (isLoadingUser) {
    // Minimal loading state — do not redesign the page.
    return null;
  }

  if (!isAuthenticated) {
    return <Navigate to="/login" replace />;
  }

  return <Outlet />;
}
