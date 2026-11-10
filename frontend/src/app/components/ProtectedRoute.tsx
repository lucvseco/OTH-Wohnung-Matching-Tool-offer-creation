import { Navigate } from 'react-router';
import { useAuth } from '../context/AuthContext';
import { ReactNode } from 'react';

export function ProtectedRoute({ children }: { children: ReactNode }) {
  const { isAuthenticated, isLoading } = useAuth();

  // after a reload the session check is still running: redirecting now would log out a logged-in user
  if (isLoading) {
    return (
        <div role="status" className="min-h-screen flex items-center justify-center text-gray-500">
          Loading...
        </div>
    );
  }

  if (!isAuthenticated) {
    return <Navigate to="/login" replace />;
  }

  return <>{children}</>;
}
