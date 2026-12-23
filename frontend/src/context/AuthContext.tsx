import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { api } from '../lib/api';
import type {
  AuthResponse,
  LoginRequest,
  RegisterRequest,
  StoredSession,
  UserRole,
} from '../types/api';

const ACTIVE_KEY = 'tomato_active_session_v1';
const SAVED_KEY = 'tomato_saved_sessions_v1';

interface AuthContextValue {
  session: StoredSession | null;
  savedSessions: StoredSession[];
  initializing: boolean;
  backendStatus: 'checking' | 'online' | 'offline';
  checkHealth: () => Promise<boolean>;
  login: (req: LoginRequest) => Promise<StoredSession>;
  register: (req: RegisterRequest) => Promise<StoredSession>;
  switchSession: (s: StoredSession) => void;
  addSavedSession: (s: StoredSession, activate?: boolean) => void;
  removeSavedSession: (userId: string) => void;
  logout: () => void;
  hasRole: (role: UserRole) => boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

function toStoredSession(res: AuthResponse, label?: string): StoredSession {
  return {
    token: res.token,
    userId: res.userId,
    actorId: res.actorId,
    name: res.name,
    email: res.email,
    role: res.role,
    label,
  };
}

function readJson<T>(key: string): T | null {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : null;
  } catch {
    return null;
  }
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [session, setSession] = useState<StoredSession | null>(() => readJson<StoredSession>(ACTIVE_KEY));
  const [savedSessions, setSavedSessions] = useState<StoredSession[]>(
    () => readJson<StoredSession[]>(SAVED_KEY) ?? []
  );
  const [initializing, setInitializing] = useState(true);
  const [backendStatus, setBackendStatus] = useState<'checking' | 'online' | 'offline'>('checking');

  const persistActive = useCallback((s: StoredSession | null) => {
    setSession(s);
    if (s) {
      localStorage.setItem(ACTIVE_KEY, JSON.stringify(s));
    } else {
      localStorage.removeItem(ACTIVE_KEY);
    }
  }, []);

  const persistSaved = useCallback((list: StoredSession[]) => {
    setSavedSessions(list);
    localStorage.setItem(SAVED_KEY, JSON.stringify(list));
  }, []);

  const upsertSaved = useCallback(
    (s: StoredSession) => {
      setSavedSessions((prev) => {
        const filtered = prev.filter((item) => item.userId !== s.userId && item.token !== s.token);
        const next = [s, ...filtered].slice(0, 8);
        localStorage.setItem(SAVED_KEY, JSON.stringify(next));
        return next;
      });
    },
    []
  );

  const checkHealth = useCallback(async () => {
    try {
      const data = await api.health();
      const ok = data?.status === 'UP';
      setBackendStatus(ok ? 'online' : 'offline');
      return ok;
    } catch {
      setBackendStatus('offline');
      return false;
    }
  }, []);

  useEffect(() => {
    let active = true;
    (async () => {
      await checkHealth();
      const current = readJson<StoredSession>(ACTIVE_KEY);
      if (current?.token) {
        try {
          const me = await api.me(current.token);
          if (active) {
            const refreshed: StoredSession = {
              ...current,
              userId: me.userId,
              actorId: me.actorId,
              name: me.name,
              email: me.email,
              role: me.role,
            };
            persistActive(refreshed);
            upsertSaved(refreshed);
          }
        } catch (err) {
          // Only clear session if backend explicitly rejected the token (401/403)
          if (active && err && typeof err === 'object' && 'status' in err) {
            const status = Number((err as { status: number }).status);
            if (status === 401 || status === 403) {
              persistActive(null);
            }
          }
        }
      }
      if (active) setInitializing(false);
    })();

    const interval = window.setInterval(checkHealth, 30000);
    return () => {
      active = false;
      window.clearInterval(interval);
    };
  }, [checkHealth, persistActive, upsertSaved]);

  const login = useCallback(
    async (req: LoginRequest) => {
      const res = await api.login(req);
      const s = toStoredSession(res);
      persistActive(s);
      upsertSaved(s);
      return s;
    },
    [persistActive, upsertSaved]
  );

  const register = useCallback(
    async (req: RegisterRequest) => {
      const res = await api.register(req);
      const s = toStoredSession(res);
      persistActive(s);
      upsertSaved(s);
      return s;
    },
    [persistActive, upsertSaved]
  );

  const switchSession = useCallback(
    (s: StoredSession) => {
      persistActive(s);
    },
    [persistActive]
  );

  const addSavedSession = useCallback(
    (s: StoredSession, activate = false) => {
      upsertSaved(s);
      if (activate) {
        persistActive(s);
      }
    },
    [persistActive, upsertSaved]
  );

  const removeSavedSession = useCallback(
    (userId: string) => {
      const next = savedSessions.filter((item) => item.userId !== userId);
      persistSaved(next);
      if (session?.userId === userId) {
        persistActive(next[0] ?? null);
      }
    },
    [persistActive, persistSaved, savedSessions, session]
  );

  const logout = useCallback(() => {
    persistActive(null);
  }, [persistActive]);

  const hasRole = useCallback((role: UserRole) => session?.role === role, [session]);

  return (
    <AuthContext.Provider
      value={{
        session,
        savedSessions,
        initializing,
        backendStatus,
        checkHealth,
        login,
        register,
        switchSession,
        addSavedSession,
        removeSavedSession,
        logout,
        hasRole,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
