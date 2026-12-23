import React, { useState } from 'react';
import { Link, NavLink, useNavigate } from 'react-router-dom';
import {
  Bike,
  ChefHat,
  FlaskConical,
  LayoutDashboard,
  LogIn,
  LogOut,
  Menu,
  Package,
  RefreshCw,
  ShoppingBag,
  Trash2,
  UtensilsCrossed,
  X,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { useCart } from '../context/CartContext';
import { DevSandboxModal } from './DevSandboxModal';
import { RoleBadge } from './StatusBadge';

export function Layout({ children }: { children: React.ReactNode }) {
  const {
    session,
    savedSessions,
    backendStatus,
    checkHealth,
    switchSession,
    removeSavedSession,
    logout,
  } = useAuth();
  const { itemCount } = useCart();
  const navigate = useNavigate();
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [sandboxOpen, setSandboxOpen] = useState(false);

  const navItems: Array<{ to: string; label: string; icon: React.ReactNode; badge?: number }> = [
    { to: '/', label: 'Restaurants', icon: <UtensilsCrossed className="h-4 w-4" /> },
  ];

  if (session?.role === 'CUSTOMER') {
    navItems.push(
      { to: '/cart', label: 'Cart & Checkout', icon: <ShoppingBag className="h-4 w-4" />, badge: itemCount || undefined },
      { to: '/orders', label: 'My Orders', icon: <Package className="h-4 w-4" /> }
    );
  } else if (session?.role === 'RESTAURANT') {
    navItems.push(
      { to: '/restaurant', label: 'Kitchen Board', icon: <ChefHat className="h-4 w-4" /> },
      { to: '/orders', label: 'All Orders', icon: <Package className="h-4 w-4" /> }
    );
  } else if (session?.role === 'RIDER') {
    navItems.push(
      { to: '/rider', label: 'Rider Console', icon: <Bike className="h-4 w-4" /> },
      { to: '/orders', label: 'My Deliveries', icon: <Package className="h-4 w-4" /> }
    );
  } else if (session?.role === 'ADMIN') {
    navItems.push(
      { to: '/admin', label: 'Ops Dashboard', icon: <LayoutDashboard className="h-4 w-4" /> },
      { to: '/orders', label: 'All Orders', icon: <Package className="h-4 w-4" /> }
    );
  }

  const handleSwitch = (target: typeof savedSessions[number]) => {
    switchSession(target);
    setSidebarOpen(false);
    if (target.role === 'RESTAURANT') navigate('/restaurant');
    else if (target.role === 'RIDER') navigate('/rider');
    else if (target.role === 'ADMIN') navigate('/admin');
    else navigate('/');
  };

  const sidebarContent = (
    <div className="flex h-full flex-col">
      {/* Brand */}
      <div className="flex items-center justify-between px-5 py-5">
        <Link to="/" onClick={() => setSidebarOpen(false)} className="flex items-center gap-2.5">
          <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-gradient-to-br from-tomato-500 to-tomato-600 text-white shadow-sm">
            <span className="text-lg font-extrabold leading-none">T</span>
          </div>
          <div>
            <span className="block text-base font-extrabold tracking-tight text-slate-900">
              Tomato
            </span>
            <span className="block text-[10px] font-semibold uppercase tracking-wider text-slate-400">
              Live Dispatch
            </span>
          </div>
        </Link>
        <button
          type="button"
          onClick={() => setSidebarOpen(false)}
          className="rounded-lg p-1 text-slate-400 hover:bg-slate-100 lg:hidden"
        >
          <X className="h-5 w-5" />
        </button>
      </div>

      {/* Nav */}
      <nav className="flex-1 space-y-1 overflow-y-auto px-3 py-2">
        <div className="mb-1.5 px-3 text-[10px] font-bold uppercase tracking-wider text-slate-400">
          Workspace
        </div>
        {navItems.map((item) => (
          <NavLink
            key={item.to}
            to={item.to}
            end={item.to === '/'}
            onClick={() => setSidebarOpen(false)}
            className={({ isActive }) =>
              `flex items-center justify-between rounded-xl px-3 py-2.5 text-sm font-semibold transition ${
                isActive
                  ? 'bg-tomato-50 text-tomato-700'
                  : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
              }`
            }
          >
            <span className="flex items-center gap-2.5">
              {item.icon}
              {item.label}
            </span>
            {item.badge !== undefined && (
              <span className="rounded-full bg-tomato-500 px-2 py-0.5 text-[11px] font-bold text-white">
                {item.badge}
              </span>
            )}
          </NavLink>
        ))}

        {/* Quick role switcher for multi-actor testing */}
        {savedSessions.length > 0 && (
          <div className="mt-6 pt-4 border-t border-slate-100">
            <div className="mb-2 flex items-center justify-between px-3">
              <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400">
                Saved Sessions
              </span>
              <span className="text-[10px] font-semibold text-slate-400">
                {savedSessions.length}
              </span>
            </div>
            <div className="space-y-1">
              {savedSessions.map((s) => {
                const isCurrent = session?.userId === s.userId && session?.token === s.token;
                return (
                  <div
                    key={s.userId + s.token.slice(-6)}
                    className={`group flex items-center justify-between rounded-xl px-2.5 py-2 text-xs transition ${
                      isCurrent
                        ? 'bg-slate-900 text-white shadow-sm'
                        : 'text-slate-600 hover:bg-slate-100'
                    }`}
                  >
                    <button
                      type="button"
                      onClick={() => handleSwitch(s)}
                      className="flex min-w-0 flex-1 flex-col items-start text-left"
                    >
                      <span className="truncate w-full font-semibold">
                        {s.name}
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
      <div className="space-y-2 border-t border-slate-100 p-3">
        <button
          type="button"
          onClick={() => {
            setSandboxOpen(true);
            setSidebarOpen(false);
          }}
          className="flex w-full items-center justify-center gap-2 rounded-xl border border-violet-200 bg-violet-50/70 px-3 py-2 text-xs font-bold text-violet-700 transition hover:bg-violet-100"
        >
          <FlaskConical className="h-3.5 w-3.5" />
          Quick Demo Sandbox
        </button>

        {session ? (
          <div className="flex items-center justify-between gap-2 rounded-xl border border-slate-200 bg-slate-50 px-3 py-2.5">
            <div className="min-w-0">
              <div className="truncate text-xs font-bold text-slate-900">{session.name}</div>
              <div className="mt-0.5 flex items-center gap-1.5">
                <RoleBadge role={session.role} />
              </div>
            </div>
            <button
              type="button"
              onClick={() => {
                logout();
                navigate('/auth');
              }}
              className="rounded-lg p-1.5 text-slate-400 hover:bg-white hover:text-rose-600"
              title="Sign out"
            >
              <LogOut className="h-4 w-4" />
            </button>
          </div>
        ) : (
          <Link
            to="/auth"
            onClick={() => setSidebarOpen(false)}
            className="flex w-full items-center justify-center gap-2 rounded-xl bg-tomato-500 px-3 py-2.5 text-sm font-bold text-white shadow-sm transition hover:bg-tomato-600"
          >
            <LogIn className="h-4 w-4" />
            Sign In / Register
          </Link>
        )}
      </div>
    </div>
  );

  return (
    <div className="flex min-h-screen bg-[#F8F9FB]">
      {/* Desktop sidebar */}
      <aside className="sticky top-0 hidden h-screen w-64 shrink-0 border-r border-slate-200/80 bg-white lg:block">
        {sidebarContent}
      </aside>

      {/* Mobile drawer */}
      {sidebarOpen && (
        <div className="fixed inset-0 z-40 flex lg:hidden">
          <div
            className="fixed inset-0 bg-slate-900/40 backdrop-blur-sm"
            onClick={() => setSidebarOpen(false)}
          />
          <aside className="relative z-50 h-full w-64 bg-white shadow-float">
            {sidebarContent}
          </aside>
        </div>
      )}

      {/* Main area */}
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="sticky top-0 z-30 flex h-14 items-center justify-between border-b border-slate-200/80 bg-white/90 px-4 backdrop-blur lg:px-6">
          <div className="flex items-center gap-3">
            <button
              type="button"
              onClick={() => setSidebarOpen(true)}
              className="rounded-lg p-1.5 text-slate-600 hover:bg-slate-100 lg:hidden"
              aria-label="Open menu"
            >
              <Menu className="h-5 w-5" />
            </button>
            <div className="flex items-center gap-2 text-xs font-semibold">
              <span
                className={`inline-flex h-2 w-2 rounded-full ${
                  backendStatus === 'online'
                    ? 'bg-emerald-500'
                    : backendStatus === 'offline'
                      ? 'bg-rose-500'
                      : 'bg-amber-400 animate-pulse'
                }`}
              />
              <span className="text-slate-600">
                API{' '}
                {backendStatus === 'online'
                  ? 'Connected'
                  : backendStatus === 'offline'
                    ? 'Unreachable'
                    : 'Checking…'}
              </span>
              <button
                type="button"
                onClick={checkHealth}
                className="rounded p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-700"
                title="Recheck backend health"
              >
                <RefreshCw className="h-3 w-3" />
              </button>
            </div>
          </div>

          <div className="flex items-center gap-2">
            {session?.role === 'CUSTOMER' && (
              <Link
                to="/cart"
                className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3 py-1.5 text-xs font-bold text-slate-700 shadow-sm transition hover:border-tomato-200 hover:text-tomato-600"
              >
                <ShoppingBag className="h-3.5 w-3.5" />
                Cart
                {itemCount > 0 && (
                  <span className="rounded-full bg-tomato-500 px-1.5 py-0.2 text-[10px] text-white">
                    {itemCount}
                  </span>
                )}
              </Link>
            )}
            <a
              href="http://localhost:8080/docs"
              target="_blank"
              rel="noreferrer"
              className="hidden rounded-xl border border-slate-200 px-3 py-1.5 text-xs font-semibold text-slate-600 transition hover:bg-slate-50 sm:inline-flex"
            >
              Swagger Docs
            </a>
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
