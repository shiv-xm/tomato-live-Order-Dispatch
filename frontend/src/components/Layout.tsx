import React, { useEffect, useState } from 'react';
import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';
import {
  Bike,
  ChefHat,
  ExternalLink,
  FlaskConical,
  LayoutDashboard,
  LogIn,
  LogOut,
  Menu,
  Package,
  PanelLeftClose,
  PanelLeftOpen,
  RefreshCw,
  ShoppingBag,
  Trash2,
  UtensilsCrossed,
  X,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { useCart } from '../context/CartContext';
import { API_BASE_URL } from '../lib/api';
import { DevSandboxModal } from './DevSandboxModal';
import { RoleBadge } from './StatusBadge';
import { useToast } from './Toast';

const SIDEBAR_COLLAPSED_KEY = 'tomato_sidebar_collapsed_v1';

export function Layout({ children }: { children: React.ReactNode }) {
  const {
    session,
    savedSessions,
    backendStatus,
    checkHealth,
    switchSession,
    removeSavedSession,
    clearAllSavedSessions,
    logout,
  } = useAuth();
  const { itemCount } = useCart();
  const toast = useToast();
  const navigate = useNavigate();
  const location = useLocation();

  const [mobileOpen, setMobileOpen] = useState(false);
  const [collapsed, setCollapsed] = useState<boolean>(() => {
    try {
      return localStorage.getItem(SIDEBAR_COLLAPSED_KEY) === 'true';
    } catch {
      return false;
    }
  });
  const [sandboxOpen, setSandboxOpen] = useState(false);
  const [switchingToken, setSwitchingToken] = useState<string | null>(null);

  useEffect(() => {
    try {
      localStorage.setItem(SIDEBAR_COLLAPSED_KEY, String(collapsed));
    } catch {
      // ignore storage quota errors
    }
  }, [collapsed]);

  const isAuthPage = location.pathname.startsWith('/auth');
  // Never show the sidebar on /auth or when logged out
  const showSidebar = Boolean(session) && !isAuthPage;
  const docsUrl = `${API_BASE_URL || 'http://localhost:8080'}/docs`;

  const navItems: Array<{ to: string; label: string; icon: React.ReactNode; badge?: number }> = [
    { to: '/', label: 'Restaurants', icon: <UtensilsCrossed className="h-4 w-4 shrink-0" /> },
  ];

  if (session?.role === 'CUSTOMER') {
    navItems.push(
      {
        to: '/cart',
        label: 'Cart & Checkout',
        icon: <ShoppingBag className="h-4 w-4 shrink-0" />,
        badge: itemCount || undefined,
      },
      { to: '/orders', label: 'My Orders', icon: <Package className="h-4 w-4 shrink-0" /> }
    );
  } else if (session?.role === 'RESTAURANT') {
    navItems.push(
      { to: '/restaurant', label: 'Kitchen Board', icon: <ChefHat className="h-4 w-4 shrink-0" /> },
      { to: '/orders', label: 'All Orders', icon: <Package className="h-4 w-4 shrink-0" /> }
    );
  } else if (session?.role === 'RIDER') {
    navItems.push(
      { to: '/rider', label: 'Rider Console', icon: <Bike className="h-4 w-4 shrink-0" /> },
      { to: '/orders', label: 'My Deliveries', icon: <Package className="h-4 w-4 shrink-0" /> }
    );
  } else if (session?.role === 'ADMIN') {
    navItems.push(
      { to: '/admin', label: 'Ops Dashboard', icon: <LayoutDashboard className="h-4 w-4 shrink-0" /> },
      { to: '/orders', label: 'All Orders', icon: <Package className="h-4 w-4 shrink-0" /> }
    );
  }

  const handleSwitch = async (target: (typeof savedSessions)[number]) => {
    setSwitchingToken(target.token);
    const ok = await switchSession(target);
    setSwitchingToken(null);
    setMobileOpen(false);
    if (!ok) {
      toast.error(`Session "${target.name}" expired or invalid and was removed.`);
      return;
    }
    toast.success(`Switched to ${target.name} (${target.role})`);
    if (target.role === 'RESTAURANT') navigate('/restaurant');
    else if (target.role === 'RIDER') navigate('/rider');
    else if (target.role === 'ADMIN') navigate('/admin');
    else navigate('/');
  };

  const handleLogout = () => {
    logout();
    setMobileOpen(false);
    navigate('/auth');
  };

  const renderApiPill = (compact = false) => (
    <div className="flex items-center gap-1.5 rounded-full border border-slate-200 bg-slate-50 px-2.5 py-1 text-[11px] font-semibold">
      <span
        className={`inline-flex h-2 w-2 shrink-0 rounded-full ${
          backendStatus === 'online'
            ? 'bg-emerald-500'
            : backendStatus === 'offline'
              ? 'bg-rose-500'
              : 'animate-pulse bg-amber-400'
        }`}
      />
      <span className="whitespace-nowrap text-slate-600">
        {compact
          ? backendStatus === 'online'
            ? 'Live'
            : backendStatus === 'offline'
              ? 'Offline'
              : '…'
          : `API ${
              backendStatus === 'online'
                ? 'Connected'
                : backendStatus === 'offline'
                  ? 'Unreachable'
                  : 'Checking…'
            }`}
      </span>
      <button
        type="button"
        onClick={checkHealth}
        className="rounded p-0.5 text-slate-400 transition hover:bg-slate-200 hover:text-slate-700"
        title="Recheck backend health"
      >
        <RefreshCw className="h-3 w-3" />
      </button>
    </div>
  );

  const renderSidebarInner = (isRail: boolean) => (
    <div className="flex h-full flex-col">
      {/* Brand + Collapse Toggle */}
      <div
        className={`flex h-16 items-center border-b border-slate-100 ${
          isRail ? 'justify-center px-2' : 'justify-between px-4'
        }`}
      >
        <Link
          to="/"
          onClick={() => setMobileOpen(false)}
          className="flex min-w-0 items-center gap-2.5"
          title="Tomato Live Dispatch"
        >
          <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-gradient-to-br from-tomato-500 to-tomato-600 text-white shadow-sm">
            <span className="text-lg font-extrabold leading-none">T</span>
          </div>
          {!isRail && (
            <div className="min-w-0">
              <span className="block truncate text-base font-extrabold tracking-tight text-slate-900">
                Tomato
              </span>
              <span className="block truncate text-[10px] font-semibold uppercase tracking-wider text-slate-400">
                Live Dispatch
              </span>
            </div>
          )}
        </Link>

        {!isRail && (
          <>
            <button
              type="button"
              onClick={() => setCollapsed(true)}
              className="hidden rounded-lg p-1.5 text-slate-400 transition hover:bg-slate-100 hover:text-slate-700 lg:inline-flex"
              title="Collapse sidebar"
              aria-label="Collapse sidebar"
            >
              <PanelLeftClose className="h-4 w-4" />
            </button>
            <button
              type="button"
              onClick={() => setMobileOpen(false)}
              className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-100 lg:hidden"
              aria-label="Close menu"
            >
              <X className="h-5 w-5" />
            </button>
          </>
        )}
      </div>

      {/* Expand toggle when collapsed on desktop */}
      {isRail && (
        <div className="flex justify-center pt-3">
          <button
            type="button"
            onClick={() => setCollapsed(false)}
            className="rounded-lg p-2 text-slate-400 transition hover:bg-slate-100 hover:text-slate-700"
            title="Expand sidebar"
            aria-label="Expand sidebar"
          >
            <PanelLeftOpen className="h-4 w-4" />
          </button>
        </div>
      )}

      {/* Nav */}
      <nav className={`flex-1 space-y-1 overflow-y-auto py-3 ${isRail ? 'px-2' : 'px-3'}`}>
        {!isRail && (
          <div className="mb-1.5 px-3 text-[10px] font-bold uppercase tracking-wider text-slate-400">
            Workspace
          </div>
        )}
        {navItems.map((item) => (
          <NavLink
            key={item.to}
            to={item.to}
            end={item.to === '/'}
            onClick={() => setMobileOpen(false)}
            title={isRail ? item.label : undefined}
            className={({ isActive }) =>
              `relative flex items-center rounded-xl text-sm font-semibold transition ${
                isRail ? 'justify-center p-2.5' : 'justify-between px-3 py-2.5'
              } ${
                isActive
                  ? 'bg-tomato-50 text-tomato-700 ring-1 ring-tomato-100'
                  : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
              }`
            }
          >
            <span className="flex items-center gap-2.5">
              {item.icon}
              {!isRail && <span className="truncate">{item.label}</span>}
            </span>
            {item.badge !== undefined &&
              (isRail ? (
                <span className="absolute right-1 top-1 h-2 w-2 rounded-full bg-tomato-500" />
              ) : (
                <span className="rounded-full bg-tomato-500 px-2 py-0.5 text-[11px] font-bold text-white">
                  {item.badge}
                </span>
              ))}
          </NavLink>
        ))}

        {/* Quick role switcher (expanded view only) */}
        {!isRail && savedSessions.length > 1 && (
          <div className="mt-6 border-t border-slate-100 pt-4">
            <div className="mb-2 flex items-center justify-between px-3">
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400">
                Switch Session ({savedSessions.length})
              </span>
              <button
                type="button"
                onClick={clearAllSavedSessions}
                className="text-[10px] font-semibold text-slate-400 hover:text-rose-600"
                title="Remove all other saved sessions"
              >
                Clear
              </button>
            </div>
            <div className="space-y-1">
              {savedSessions.map((s) => {
                const isCurrent = session?.token === s.token;
                const isSwitching = switchingToken === s.token;
                return (
                  <div
                    key={s.token.slice(-12)}
                    className={`group flex items-center justify-between rounded-xl px-2.5 py-2 text-xs transition ${
                      isCurrent
                        ? 'bg-slate-900 text-white shadow-sm'
                        : 'text-slate-600 hover:bg-slate-100'
                    }`}
                  >
                    <button
                      type="button"
                      disabled={isCurrent || isSwitching}
                      onClick={() => handleSwitch(s)}
                      className="flex min-w-0 flex-1 flex-col items-start text-left disabled:cursor-default"
                    >
                      <span className="w-full truncate font-semibold">
                        {isSwitching ? 'Verifying…' : s.name}
                      </span>
                      <span
                        className={`text-[10px] font-medium uppercase tracking-wide ${
                          isCurrent ? 'text-slate-300' : 'text-slate-400'
                        }`}
                      >
                        {s.role}
                        {s.label ? ` · ${s.label}` : ''}
                      </span>
                    </button>
                    {!isCurrent && (
                      <button
                        type="button"
                        onClick={() => removeSavedSession(s.userId)}
                        className="ml-1 rounded p-1 text-slate-400 opacity-0 transition hover:bg-slate-200 hover:text-rose-600 group-hover:opacity-100"
                        title="Remove saved session"
                      >
                        <Trash2 className="h-3 w-3" />
                      </button>
                    )}
                  </div>
                );
              })}
            </div>
          </div>
        )}
      </nav>

      {/* Bottom utilities */}
      <div className={`space-y-2 border-t border-slate-100 ${isRail ? 'p-2' : 'p-3'}`}>
        <button
          type="button"
          onClick={() => {
            setSandboxOpen(true);
            setMobileOpen(false);
          }}
          title={isRail ? 'Quick Demo Sandbox' : undefined}
          className={`flex w-full items-center justify-center gap-2 rounded-xl border border-violet-200 bg-violet-50/70 text-xs font-bold text-violet-700 transition hover:bg-violet-100 ${
            isRail ? 'p-2.5' : 'px-3 py-2'
          }`}
        >
          <FlaskConical className="h-4 w-4 shrink-0" />
          {!isRail && <span>Quick Demo Sandbox</span>}
        </button>

        {session &&
          (isRail ? (
            <button
              type="button"
              onClick={handleLogout}
              title={`Sign out (${session.name})`}
              className="flex w-full items-center justify-center rounded-xl border border-slate-200 bg-slate-50 p-2.5 text-slate-500 transition hover:border-rose-200 hover:bg-rose-50 hover:text-rose-600"
            >
              <LogOut className="h-4 w-4" />
            </button>
          ) : (
            <div className="flex items-center justify-between gap-2 rounded-xl border border-slate-200 bg-slate-50 px-3 py-2.5">
              <div className="min-w-0">
                <div className="truncate text-xs font-bold text-slate-900">{session.name}</div>
                <div className="mt-0.5 flex items-center gap-1.5">
                  <RoleBadge role={session.role} />
                </div>
              </div>
              <button
                type="button"
                onClick={handleLogout}
                className="shrink-0 rounded-lg p-1.5 text-slate-400 transition hover:bg-white hover:text-rose-600"
                title="Sign out"
              >
                <LogOut className="h-4 w-4" />
              </button>
            </div>
          ))}
      </div>
    </div>
  );

  // Full-screen clean shell when logged out or on /auth (NO sidebar)
  if (!showSidebar) {
    return (
      <div className="flex min-h-screen w-full flex-col overflow-x-hidden bg-[#F8F9FB]">
        <header className="sticky top-0 z-30 flex h-16 items-center justify-between gap-3 border-b border-slate-200/80 bg-white/90 px-4 backdrop-blur lg:px-8">
          <div className="flex min-w-0 items-center gap-4">
            <Link to="/" className="flex shrink-0 items-center gap-2.5">
              <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-gradient-to-br from-tomato-500 to-tomato-600 text-white shadow-sm">
                <span className="text-lg font-extrabold leading-none">T</span>
              </div>
              <div className="hidden sm:block">
                <span className="block text-sm font-extrabold leading-tight tracking-tight text-slate-900">
                  Tomato
                </span>
                <span className="block text-[9px] font-bold uppercase tracking-wider text-slate-400">
                  Live Dispatch
                </span>
              </div>
            </Link>
            <div className="hidden sm:block">{renderApiPill()}</div>
            <div className="sm:hidden">{renderApiPill(true)}</div>
          </div>

          <div className="flex shrink-0 items-center gap-2">
            <Link
              to="/"
              className={`hidden items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition md:inline-flex ${
                location.pathname === '/'
                  ? 'bg-tomato-50 text-tomato-700'
                  : 'text-slate-600 hover:bg-slate-100'
              }`}
            >
              <UtensilsCrossed className="h-3.5 w-3.5" />
              Restaurants
            </Link>
            <button
              type="button"
              onClick={() => setSandboxOpen(true)}
              className="hidden items-center gap-1.5 rounded-xl border border-violet-200 bg-violet-50 px-3 py-1.5 text-xs font-bold text-violet-700 transition hover:bg-violet-100 md:inline-flex"
            >
              <FlaskConical className="h-3.5 w-3.5" />
              Demo Sandbox
            </button>
            <a
              href={docsUrl}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1 whitespace-nowrap rounded-xl border border-slate-200 bg-white px-3 py-1.5 text-xs font-semibold text-slate-600 transition hover:bg-slate-50"
            >
              Docs
              <ExternalLink className="h-3 w-3 text-slate-400" />
            </a>
            {!isAuthPage && (
              <Link
                to="/auth"
                className="inline-flex items-center gap-1.5 whitespace-nowrap rounded-xl bg-tomato-500 px-3.5 py-1.5 text-xs font-bold text-white shadow-sm transition hover:bg-tomato-600"
              >
                <LogIn className="h-3.5 w-3.5" />
                Sign In
              </Link>
            )}
          </div>
        </header>

        {backendStatus === 'offline' && (
          <div className="border-b border-amber-200 bg-amber-50 px-4 py-2 text-center text-xs font-medium text-amber-800">
            Cannot reach the Spring Boot backend at <code className="font-mono">localhost:8080</code>.
            Start the backend (<code className="font-mono">docker compose up -d</code>) and refresh.
          </div>
        )}

        <main className="mx-auto flex w-full max-w-7xl flex-1 flex-col justify-center p-4 lg:p-6">
          {children}
        </main>

        {sandboxOpen && <DevSandboxModal onClose={() => setSandboxOpen(false)} />}
      </div>
    );
  }

  // Authenticated workspace shell with collapsible desktop sidebar + mobile drawer
  return (
    <div className="flex min-h-screen w-full overflow-x-hidden bg-[#F8F9FB]">
      {/* Desktop collapsible sidebar */}
      <aside
        className={`sticky top-0 hidden h-screen shrink-0 border-r border-slate-200/80 bg-white transition-all duration-200 ease-in-out lg:block ${
          collapsed ? 'w-[76px]' : 'w-64'
        }`}
      >
        {renderSidebarInner(collapsed)}
      </aside>

      {/* Mobile slide-over drawer */}
      {mobileOpen && (
        <div className="fixed inset-0 z-40 flex lg:hidden">
          <div
            className="fixed inset-0 bg-slate-900/40 backdrop-blur-sm"
            onClick={() => setMobileOpen(false)}
          />
          <aside className="relative z-50 h-full w-64 bg-white shadow-float">
            {renderSidebarInner(false)}
          </aside>
        </div>
      )}

      {/* Main area */}
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="sticky top-0 z-30 flex h-16 items-center justify-between gap-3 border-b border-slate-200/80 bg-white/90 px-4 backdrop-blur lg:px-6">
          <div className="flex min-w-0 items-center gap-2.5">
            {/* Mobile drawer open button */}
            <button
              type="button"
              onClick={() => setMobileOpen(true)}
              className="rounded-lg p-1.5 text-slate-600 hover:bg-slate-100 lg:hidden"
              aria-label="Open menu"
            >
              <Menu className="h-5 w-5" />
            </button>
            {/* Desktop quick toggle when sidebar is collapsed */}
            {collapsed && (
              <button
                type="button"
                onClick={() => setCollapsed(false)}
                className="hidden rounded-lg p-1.5 text-slate-500 hover:bg-slate-100 hover:text-slate-800 lg:inline-flex"
                title="Open sidebar"
                aria-label="Open sidebar"
              >
                <PanelLeftOpen className="h-4 w-4" />
              </button>
            )}
            <div className="hidden sm:block">{renderApiPill()}</div>
            <div className="sm:hidden">{renderApiPill(true)}</div>
          </div>

          <div className="flex shrink-0 items-center gap-2">
            {session?.role === 'CUSTOMER' && (
              <Link
                to="/cart"
                className="inline-flex items-center gap-1.5 whitespace-nowrap rounded-xl border border-slate-200 bg-white px-3 py-1.5 text-xs font-bold text-slate-700 shadow-sm transition hover:border-tomato-200 hover:text-tomato-600"
              >
                <ShoppingBag className="h-3.5 w-3.5" />
                Cart
                {itemCount > 0 && (
                  <span className="rounded-full bg-tomato-500 px-1.5 py-0.5 text-[10px] leading-none text-white">
                    {itemCount}
                  </span>
                )}
              </Link>
            )}
            <a
              href={docsUrl}
              target="_blank"
              rel="noreferrer"
              className="hidden items-center gap-1 whitespace-nowrap rounded-xl border border-slate-200 bg-white px-3 py-1.5 text-xs font-semibold text-slate-600 transition hover:bg-slate-50 sm:inline-flex"
            >
              Swagger Docs
              <ExternalLink className="h-3 w-3 text-slate-400" />
            </a>
            {session && (
              <button
                type="button"
                onClick={handleLogout}
                className="inline-flex items-center gap-1.5 whitespace-nowrap rounded-xl border border-slate-200 bg-white px-3 py-1.5 text-xs font-semibold text-slate-600 transition hover:border-rose-200 hover:bg-rose-50 hover:text-rose-600"
                title="Sign out"
              >
                <LogOut className="h-3.5 w-3.5" />
                <span className="hidden sm:inline">Logout</span>
              </button>
            )}
          </div>
        </header>

        {backendStatus === 'offline' && (
          <div className="border-b border-amber-200 bg-amber-50 px-4 py-2 text-xs font-medium text-amber-800 lg:px-6">
            Cannot reach the Spring Boot backend at <code className="font-mono">localhost:8080</code>.
            Start the backend (<code className="font-mono">docker compose up -d</code>) and click refresh above.
          </div>
        )}

        <main className="mx-auto w-full max-w-7xl flex-1 p-4 lg:p-6">{children}</main>
      </div>

      {sandboxOpen && <DevSandboxModal onClose={() => setSandboxOpen(false)} />}
    </div>
  );
}
