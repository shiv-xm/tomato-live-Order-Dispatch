import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Activity,
  Bike,
  Flame,
  LayoutDashboard,
  Radio,
  RefreshCw,
  Server,
  ShoppingBag,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { api } from '../lib/api';
import type { AdminMetricsResponse } from '../types/api';

export function AdminDashboardPage() {
  const { session } = useAuth();
  const [metrics, setMetrics] = useState<AdminMetricsResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async (quiet = false) => {
    if (!session || session.role !== 'ADMIN') return;
    if (!quiet) setLoading(true);
    setError(null);
    try {
      const data = await api.getAdminMetrics(session.token);
      setMetrics(data);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load metrics');
    } finally {
      if (!quiet) setLoading(false);
    }
  }, [session]);

  useEffect(() => {
    load();
    const timer = window.setInterval(() => load(true), 5000);
    return () => window.clearInterval(timer);
  }, [load]);

  if (!session || session.role !== 'ADMIN') {
    return (
      <div className="rounded-3xl border border-dashed border-slate-300 bg-white p-12 text-center">
        <LayoutDashboard className="mx-auto h-10 w-10 text-slate-300" />
        <h2 className="mt-3 text-base font-bold text-slate-900">Admin Operations Console</h2>
        <p className="mt-1 text-sm text-slate-500">
          Requires an <span className="font-bold">ADMIN</span> JWT to access <code className="font-mono">/api/admin/metrics</code>.
        </p>
        <Link
          to="/auth"
          className="mt-4 inline-flex rounded-xl bg-tomato-500 px-5 py-2.5 text-sm font-bold text-white"
        >
          Sign In as Admin
        </Link>
      </div>
    );
  }

  const orderCounts: Record<string, number> = metrics?.orders_by_status ?? {};
  const maxOrderCount = Math.max(1, ...Object.values(orderCounts));
  const offerCounts: Record<string, number> = metrics?.offers_by_status ?? {};
  const maxOfferCount = Math.max(1, ...Object.values(offerCounts));

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-extrabold tracking-tight text-slate-900">
            Operations Dashboard
          </h1>
          <p className="text-sm text-slate-500">
            Live PostgreSQL, Redis, Outbox, and SSE telemetry. Auto-refreshes every 5s.
          </p>
        </div>
        <button
          type="button"
          onClick={() => load(false)}
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-xs font-bold text-slate-700 shadow-sm hover:bg-slate-50"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} /> Refresh
        </button>
      </div>

      {error && (
        <div className="rounded-2xl border border-rose-200 bg-rose-50 p-4 text-sm font-medium text-rose-700">
          {error}
        </div>
      )}

      {metrics && (
        <>
          {/* KPI Cards */}
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            <KpiCard
              label="Unassigned Ready"
              value={metrics.unassigned_ready_orders}
              icon={<ShoppingBag className="h-5 w-5 text-amber-600" />}
              bg="bg-amber-50"
              sub={`Demand ratio: ${metrics.demand_to_rider_ratio}×`}
            />
            <KpiCard
              label="Online Riders"
              value={metrics.online_riders}
              icon={<Bike className="h-5 w-5 text-emerald-600" />}
              bg="bg-emerald-50"
              sub={`${metrics.offline_riders} offline`}
            />
            <KpiCard
              label="Surge Multiplier"
              value={`${metrics.surge_multiplier.toFixed(2)}×`}
              icon={<Flame className="h-5 w-5 text-tomato-600" />}
              bg="bg-tomato-50"
              sub={metrics.surge_multiplier > 1 ? 'Dynamic surge active' : 'Normal pricing'}
            />
            <KpiCard
              label="Active SSE Streams"
              value={metrics.active_sse_streams}
              icon={<Radio className="h-5 w-5 text-indigo-600" />}
              bg="bg-indigo-50"
              sub={`Outbox: ${metrics.outbox_pending} pending / ${metrics.outbox_failed} failed`}
            />
          </div>

          {/* Breakdowns */}
          <div className="grid gap-6 lg:grid-cols-2">
            <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
              <div className="flex items-center gap-2">
                <Activity className="h-4 w-4 text-tomato-500" />
                <h2 className="text-sm font-bold text-slate-900">Orders by Status</h2>
              </div>
              <div className="mt-4 space-y-3">
                {Object.entries(orderCounts).map(([status, count]) => (
                  <div key={status}>
                    <div className="mb-1 flex items-center justify-between text-xs">
                      <span className="font-bold text-slate-700">{status}</span>
                      <span className="font-mono font-bold tabular-nums text-slate-900">
                        {count}
                      </span>
                    </div>
                    <div className="h-2.5 w-full overflow-hidden rounded-full bg-slate-100">
                      <div
                        className="h-full rounded-full bg-gradient-to-r from-tomato-500 to-orange-400 transition-all"
                        style={{ width: `${Math.round((count / maxOrderCount) * 100)}%` }}
                      />
                    </div>
                  </div>
                ))}
              </div>
            </div>

            <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
              <div className="flex items-center gap-2">
                <Server className="h-4 w-4 text-indigo-500" />
                <h2 className="text-sm font-bold text-slate-900">Dispatch Offers by Status</h2>
              </div>
              <div className="mt-4 space-y-3">
                {Object.entries(offerCounts).map(([status, count]) => (
                  <div key={status}>
                    <div className="mb-1 flex items-center justify-between text-xs">
                      <span className="font-bold text-slate-700">{status}</span>
                      <span className="font-mono font-bold tabular-nums text-slate-900">
                        {count}
                      </span>
                    </div>
                    <div className="h-2.5 w-full overflow-hidden rounded-full bg-slate-100">
                      <div
                        className="h-full rounded-full bg-gradient-to-r from-indigo-500 to-sky-400 transition-all"
                        style={{ width: `${Math.round((count / maxOfferCount) * 100)}%` }}
                      />
                    </div>
                  </div>
                ))}
              </div>
            </div>
          </div>
        </>
      )}
    </div>
  );
}

function KpiCard({
  label,
  value,
  sub,
  icon,
  bg,
}: {
  label: string;
  value: string | number;
  sub: string;
  icon: React.ReactNode;
  bg: string;
}) {
  return (
    <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
      <div className="flex items-start justify-between">
        <div>
          <p className="text-xs font-bold uppercase tracking-wider text-slate-400">{label}</p>
          <p className="mt-2 text-3xl font-extrabold tabular-nums text-slate-900">{value}</p>
          <p className="mt-1 text-xs font-medium text-slate-500">{sub}</p>
        </div>
        <div className={`flex h-11 w-11 items-center justify-center rounded-2xl ${bg}`}>
          {icon}
        </div>
      </div>
    </div>
  );
}
