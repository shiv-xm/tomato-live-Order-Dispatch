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
  authNotice: string | null;
  clearAuthNotice: () => void;
  checkHealth: () => Promise<boolean>;
  login: (req: LoginRequest) => Promise<StoredSession>;
  register: (req: RegisterRequest) => Promise<StoredSession>;
  switchSession: (s: StoredSession) => Promise<boolean>;
  addSavedSession: (s: StoredSession, activate?: boolean) => void;
  removeSavedSession: (userId: string) => void;
  clearAllSavedSessions: () => void;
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

/** Client-side check for expired JWTs (never substitutes for server signature verification). */
function isJwtExpired(token: string): boolean {
  try {
    const parts = token.split('.');
    if (parts.length !== 3) return true;
    const base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
    const padded = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=');
    const payload = JSON.parse(atob(padded)) as { exp?: number };
    if (typeof payload.exp === 'number') {
      return payload.exp * 1000 <= Date.now() + 5000;
    }
    return false;
  } catch {
    return true;
  }
}

function isSameSession(a: StoredSession, b: StoredSession): boolean {
  if (a.token === b.token) return true;
  if (a.userId === b.userId) return true;
  if (a.actorId && b.actorId && a.actorId === b.actorId && a.role === b.role) return true;
  return false;
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [session, setSession] = useState<StoredSession | null>(() => {
    const stored = readJson<StoredSession>(ACTIVE_KEY);
    if (stored?.token && isJwtExpired(stored.token)) {
      localStorage.removeItem(ACTIVE_KEY);
      return null;
    }
    return stored;
  });
  const [savedSessions, setSavedSessions] = useState<StoredSession[]>(() => {
    const list = readJson<StoredSession[]>(SAVED_KEY) ?? [];
    const valid = list.filter((s) => s?.token && !isJwtExpired(s.token));
    if (valid.length !== list.length) {
      localStorage.setItem(SAVED_KEY, JSON.stringify(valid));
    }
    return valid;
  });
  const [initializing, setInitializing] = useState(true);
  const [backendStatus, setBackendStatus] = useState<'checking' | 'online' | 'offline'>('checking');
  const [authNotice, setAuthNotice] = useState<string | null>(null);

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
    if (list.length > 0) {
      localStorage.setItem(SAVED_KEY, JSON.stringify(list));
    } else {
      localStorage.removeItem(SAVED_KEY);
    }
  }, []);

  const upsertSaved = useCallback((s: StoredSession) => {
    setSavedSessions((prev) => {
      const filtered = prev.filter((item) => !isSameSession(item, s));
      const next = [s, ...filtered].slice(0, 8);
      localStorage.setItem(SAVED_KEY, JSON.stringify(next));
      return next;
    });
  }, []);

  const removeByToken = useCallback((badToken: string) => {
    setSavedSessions((prev) => {
      const next = prev.filter((item) => item.token !== badToken);
      if (next.length > 0) localStorage.setItem(SAVED_KEY, JSON.stringify(next));
      else localStorage.removeItem(SAVED_KEY);
      return next;
    });
  }, []);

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

  // Automatically invalidate dead active sessions whenever any authenticated request returns 401
  useEffect(() => {
    const onAuthInvalid = (ev: Event) => {
      const badToken = (ev as CustomEvent<{ token?: string }>).detail?.token;
      if (!badToken) return;
      removeByToken(badToken);
      setSession((prev) => {
        if (prev?.token === badToken) {
          localStorage.removeItem(ACTIVE_KEY);
          setAuthNotice('Your session expired or was signed with an old key. Please sign in again.');
          return null;
        }
        return prev;
      });
    };
    window.addEventListener('tomato:auth-invalid', onAuthInvalid);
    return () => window.removeEventListener('tomato:auth-invalid', onAuthInvalid);
  }, [removeByToken]);

  // On startup, verify backend health, active session, and saved sessions against /api/auth/me
  useEffect(() => {
    let active = true;
    (async () => {
      const healthy = await checkHealth();
      if (!active) return;

      if (healthy) {
        const current = readJson<StoredSession>(ACTIVE_KEY);
        if (current?.token) {
          if (isJwtExpired(current.token)) {
            persistActive(null);
            removeByToken(current.token);
          } else {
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
              if (active && err && typeof err === 'object' && 'status' in err) {
                const status = Number((err as { status: number }).status);
                if (status === 401 || status === 403 || status === 404) {
                  persistActive(null);
                  removeByToken(current.token);
                }
              }
            }
          }
        }

        // Prune any saved sessions whose JWTs are no longer valid on this backend instance
        const storedList = readJson<StoredSession[]>(SAVED_KEY) ?? [];
        if (storedList.length > 0) {
          const checked = await Promise.all(
            storedList.map(async (s) => {
              if (!s?.token || isJwtExpired(s.token)) return null;
              try {
                const me = await api.me(s.token);
                return {
                  ...s,
                  userId: me.userId,
                  actorId: me.actorId,
                  name: me.name,
                  email: me.email,
                  role: me.role,
                } as StoredSession;
              } catch (err) {
                if (err && typeof err === 'object' && 'status' in err) {
                  const status = Number((err as { status: number }).status);
                  if (status === 401 || status === 403 || status === 404) return null;
                }
                return s;
              }
            })
          );
          if (active) {
            const validUnique: StoredSession[] = [];
            for (const item of checked) {
              if (item && !validUnique.some((existing) => isSameSession(existing, item))) {
                validUnique.push(item);
              }
            }
            persistSaved(validUnique);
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
  }, [checkHealth, persistActive, persistSaved, removeByToken, upsertSaved]);

  const login = useCallback(
    async (req: LoginRequest) => {
      const res = await api.login(req);
      const s = toStoredSession(res);
      setAuthNotice(null);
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
      setAuthNotice(null);
      persistActive(s);
      upsertSaved(s);
      return s;
    },
    [persistActive, upsertSaved]
  );

  const switchSession = useCallback(
    async (s: StoredSession): Promise<boolean> => {
      if (!s?.token || isJwtExpired(s.token)) {
        removeByToken(s.token);
        setAuthNotice(`Saved session "${s.name}" expired and was removed.`);
        return false;
      }
      try {
        const me = await api.me(s.token);
        const refreshed: StoredSession = {
          ...s,
          userId: me.userId,
          actorId: me.actorId,
          name: me.name,
          email: me.email,
          role: me.role,
        };
        setAuthNotice(null);
        persistActive(refreshed);
        upsertSaved(refreshed);
        return true;
      } catch (err) {
        if (err && typeof err === 'object' && 'status' in err) {
          const status = Number((err as { status: number }).status);
          if (status === 401 || status === 403 || status === 404) {
            removeByToken(s.token);
            setAuthNotice(`Saved session "${s.name}" is no longer valid and was removed.`);
            return false;
          }
        }
        // Network issue: fall back to switching optimistically
        persistActive(s);
        return true;
      }
    },
    [persistActive, removeByToken, upsertSaved]
  );

  const addSavedSession = useCallback(
    (s: StoredSession, activate = false) => {
      upsertSaved(s);
      if (activate) {
        setAuthNotice(null);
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

  const clearAllSavedSessions = useCallback(() => {
    if (session) {
      persistSaved([session]);
    } else {
      persistSaved([]);
    }
  }, [persistSaved, session]);

  const logout = useCallback(() => {
    setAuthNotice(null);
    persistActive(null);
  }, [persistActive]);

  const clearAuthNotice = useCallback(() => setAuthNotice(null), []);
  const hasRole = useCallback((role: UserRole) => session?.role === role, [session]);

  return (
    <AuthContext.Provider
      value={{
        session,
        savedSessions,
        initializing,
        backendStatus,
        authNotice,
        clearAuthNotice,
        checkHealth,
        login,
        register,
        switchSession,
        addSavedSession,
        removeSavedSession,
        clearAllSavedSessions,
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
