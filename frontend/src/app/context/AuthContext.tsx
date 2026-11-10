import { createContext, useCallback, useContext, useEffect, useState, ReactNode } from 'react';
import { authApi, AuthUserResponse } from '../../services/api';
import { SESSION_EXPIRED_EVENT } from '../../services/apiError';

export type UserRole = 'student' | 'worker' | 'admin';

export interface User {
  id: string;
  email: string;
  name: string;
  role: UserRole;
  // not stored by the backend yet, the profile page only shows them when present
  gender?: 'male' | 'female' | 'diverse';
  dateOfBirth?: string;
}

interface AuthContextType {
  user: User | null;
  login: (email: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
  isAuthenticated: boolean;
  // true while the app asks the backend whether the session cookie is still valid (after a page reload)
  isLoading: boolean;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

const ROLES: Record<AuthUserResponse['role'], UserRole> = {
  STUDENT: 'student',
  EMPLOYEE: 'worker',
  ADMIN: 'admin',
};

export const toUser = (response: AuthUserResponse): User => ({
  id: String(response.userId),
  email: response.email,
  name: response.name,
  role: ROLES[response.role] ?? 'student',
});

// The login lives in the backend's HTTP session (JSESSIONID cookie), not in React state:
// on every page load the provider asks /auth/me who is logged in, so a reload keeps the user logged in
export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  const [isLoading, setIsLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;
    authApi.currentUser()
        .then(response => {
          if (!cancelled) setUser(response ? toUser(response) : null);
        })
        .catch(err => {
          // backend not reachable: treat as logged out, the login page shows the reason on the next try
          console.error('Could not restore the session:', err);
          if (!cancelled) setUser(null);
        })
        .finally(() => {
          if (!cancelled) setIsLoading(false);
        });
    return () => {
      cancelled = true;
    };
  }, []);

  // any API call answered with 401 means the session is gone (expired after 30 minutes, logged out elsewhere)
  useEffect(() => {
    const onSessionExpired = () => setUser(null);
    window.addEventListener(SESSION_EXPIRED_EVENT, onSessionExpired);
    return () => window.removeEventListener(SESSION_EXPIRED_EVENT, onSessionExpired);
  }, []);

  // throws an ApiError with the backend's reason (e.g. "Invalid email or password"), LoginPage shows it
  const login = useCallback(async (email: string, password: string) => {
    const response = await authApi.login(email.trim(), password);
    setUser(toUser(response));
  }, []);

  const logout = useCallback(async () => {
    try {
      await authApi.logout();
    } catch (err) {
      // the local logout still happens, the server session runs out on its own
      console.error('Logout request failed:', err);
    } finally {
      setUser(null);
    }
  }, []);

  return (
      <AuthContext.Provider
          value={{
            user,
            login,
            logout,
            isAuthenticated: !!user,
            isLoading,
          }}
      >
        {children}
      </AuthContext.Provider>
  );
}

export function useAuth() {
  const context = useContext(AuthContext);
  if (context === undefined) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
}
