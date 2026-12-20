import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import { getFreshToken, initKeycloak, keycloak } from './keycloak';

export type AppRole = 'USER' | 'STAFF' | 'ADMIN';

export interface AuthUser {
  id: string;
  username: string;
  email?: string;
  fullName?: string;
  roles: string[];
}

interface AuthContextValue {
  isReady: boolean;
  isAuthenticated: boolean;
  user: AuthUser | null;
  hasRole: (role: AppRole | AppRole[]) => boolean;
  login: (redirectUri?: string) => void;
  logout: () => void;
  getToken: () => Promise<string | undefined>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

function extractUser(): AuthUser | null {
  if (!keycloak.authenticated || !keycloak.tokenParsed) {
    return null;
  }
  const parsed = keycloak.tokenParsed as Record<string, unknown>;
  const realmAccess = parsed.realm_access as { roles?: string[] } | undefined;
  const roles = (realmAccess?.roles ?? []).map((r) => r.toUpperCase());

  const firstName = typeof parsed.given_name === 'string' ? parsed.given_name : '';
  const lastName = typeof parsed.family_name === 'string' ? parsed.family_name : '';
  const fullName = [firstName, lastName].filter(Boolean).join(' ') || undefined;

  return {
    id: String(parsed.sub ?? ''),
    username: String(parsed.preferred_username ?? parsed.sub ?? 'user'),
    email: typeof parsed.email === 'string' ? parsed.email : undefined,
    fullName,
    roles,
  };
}

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [isReady, setIsReady] = useState(false);
  const [isAuthenticated, setIsAuthenticated] = useState(false);
  const [user, setUser] = useState<AuthUser | null>(null);

  const syncFromKeycloak = useCallback(() => {
    const authed = Boolean(keycloak.authenticated);
    setIsAuthenticated(authed);
    setUser(authed ? extractUser() : null);
  }, []);

  useEffect(() => {
    let active = true;

    keycloak.onAuthSuccess = syncFromKeycloak;
    keycloak.onAuthRefreshSuccess = syncFromKeycloak;
    keycloak.onAuthLogout = syncFromKeycloak;
    keycloak.onTokenExpired = () => {
      keycloak.updateToken(30).catch(() => syncFromKeycloak());
    };

    initKeycloak().then(() => {
      if (!active) return;
      syncFromKeycloak();
      setIsReady(true);
    });

    return () => {
      active = false;
    };
  }, [syncFromKeycloak]);

  const login = useCallback((redirectUri?: string) => {
    keycloak.login({
      redirectUri: redirectUri ?? window.location.href,
    });
  }, []);

  const logout = useCallback(() => {
    keycloak.logout({
      redirectUri: window.location.origin,
    });
  }, []);

  const hasRole = useCallback(
    (required: AppRole | AppRole[]) => {
      if (!user) return false;
      const list = Array.isArray(required) ? required : [required];
      return list.some((r) => user.roles.includes(r.toUpperCase()));
    },
    [user]
  );

  const value = useMemo<AuthContextValue>(
    () => ({
      isReady,
      isAuthenticated,
      user,
      hasRole,
      login,
      logout,
      getToken: getFreshToken,
    }),
    [isReady, isAuthenticated, user, hasRole, login, logout]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
};

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used within AuthProvider');
  }
  return ctx;
}
