import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { ChevronRight, Package, RefreshCw, Search } from 'lucide-react';
import { OrderStatusBadge, PaymentBadge } from '../components/StatusBadge';
import { useAuth } from '../context/AuthContext';
import { api } from '../lib/api';
import { formatCurrency, formatShortId, formatTimeAgo } from '../lib/format';
import type { OrderResponse, OrderStatus } from '../types/api';

const STATUS_FILTERS: Array<OrderStatus | 'ALL'> = [
  'ALL',
  'PLACED',
  'ACCEPTED',
  'READY',
  'PICKED_UP',
  'DELIVERED',
  'CANCELLED',
];

export function OrdersPage() {
  const { session } = useAuth();
  const [orders, setOrders] = useState<OrderResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [filter, setFilter] = useState<OrderStatus | 'ALL'>('ALL');
  const [search, setSearch] = useState('');

  const loadOrders = useCallback(async () => {
    if (!session) return;
    setLoading(true);
    setError(null);
    try {
      const data = await api.listOrders(session.token);
      setOrders(data);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load orders');
    } finally {
      setLoading(false);
    }
  }, [session]);

  useEffect(() => {
    loadOrders();
  }, [loadOrders]);

  const filtered = useMemo(() => {
    return orders.filter((o) => {
      if (filter !== 'ALL' && o.status !== filter) return false;
      const q = search.trim().toLowerCase();
      if (!q) return true;
      return (
        o.id.toLowerCase().includes(q) ||
        o.delivery_address.toLowerCase().includes(q) ||
        o.items.some((i) => i.item_name.toLowerCase().includes(q))
      );
    });
  }, [orders, filter, search]);

  if (!session) {
    return (
      <div className="rounded-3xl border border-dashed border-slate-300 bg-white p-12 text-center">
        <p className="text-sm font-semibold text-slate-600">Sign in to view your orders.</p>
        <Link
          to="/auth"
          className="mt-4 inline-flex rounded-xl bg-tomato-500 px-5 py-2.5 text-sm font-bold text-white"
        >
          Sign In
        </Link>
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-extrabold tracking-tight text-slate-900">
            {session.role === 'CUSTOMER'
              ? 'My Orders'
              : session.role === 'RIDER'
                ? 'My Deliveries'
                : 'Orders'}
          </h1>
          <p className="text-sm text-slate-500">
            Click any order to view live SSE tracking, route map, and actions.
          </p>
        </div>
        <button
          type="button"
          onClick={loadOrders}
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-xs font-bold text-slate-700 shadow-sm hover:bg-slate-50"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} /> Refresh
        </button>
      </div>

      {/* Filters */}
      <div className="flex flex-col gap-3 rounded-2xl border border-slate-200 bg-white p-3.5 shadow-card sm:flex-row sm:items-center sm:justify-between">
        <div className="flex flex-wrap gap-1.5">
          {STATUS_FILTERS.map((s) => (
            <button
              key={s}
              type="button"
              onClick={() => setFilter(s)}
              className={`rounded-xl px-3 py-1.5 text-xs font-bold transition ${
                filter === s
                  ? 'bg-slate-900 text-white'
                  : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
              }`}
            >
              {s === 'ALL' ? 'All' : s.replace('_', ' ')}
            </button>
          ))}
        </div>
        <div className="relative w-full sm:w-64">
          <Search className="absolute left-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-slate-400" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search ID, address, dish…"
            className="w-full rounded-xl border border-slate-200 bg-slate-50 py-1.5 pl-8 pr-3 text-xs focus:border-tomato-400 focus:bg-white focus:outline-none"
          />
        </div>
      </div>

      {error && (
        <div className="rounded-2xl border border-rose-200 bg-rose-50 p-4 text-sm font-medium text-rose-700">
          {error}
        </div>
      )}

      {loading ? (
        <div className="space-y-3">
          {[1, 2, 3].map((i) => (
            <div key={i} className="h-24 animate-pulse rounded-2xl border border-slate-200 bg-white" />
          ))}
        </div>
      ) : filtered.length === 0 ? (
        <div className="rounded-3xl border border-dashed border-slate-300 bg-white p-12 text-center">
          <Package className="mx-auto h-10 w-10 text-slate-300" />
          <h3 className="mt-3 text-base font-bold text-slate-900">No orders match</h3>
          <p className="mt-1 text-sm text-slate-500">
            {orders.length === 0
              ? 'Orders will appear here as soon as they are created or assigned.'
              : 'Try adjusting your status filter or search query.'}
          </p>
        </div>
      ) : (
        <div className="space-y-3">
          {filtered.map((order) => (
            <Link
              key={order.id}
              to={`/orders/${order.id}`}
              className="group flex flex-col gap-3 rounded-2xl border border-slate-200 bg-white p-4 shadow-card transition hover:border-tomato-200 hover:shadow-soft sm:flex-row sm:items-center sm:justify-between"
            >
              <div className="min-w-0 flex-1">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="font-mono text-xs font-bold text-slate-500">
                    #{formatShortId(order.id)}
                  </span>
                  <OrderStatusBadge status={order.status} />
                  <PaymentBadge paid={Boolean(order.payment_completed_at)} />
                  <span className="text-[11px] font-medium text-slate-400">
                    {formatTimeAgo(order.created_at)}
                  </span>
                </div>
                <p className="mt-1.5 truncate text-sm font-bold text-slate-900">
                  {order.items.map((i) => `${i.quantity}× ${i.item_name}`).join(', ')}
                </p>
                <p className="mt-0.5 truncate text-xs text-slate-500">{order.delivery_address}</p>
              </div>

              <div className="flex items-center justify-between gap-4 sm:justify-end">
                <div className="text-right">
                  <div className="text-base font-extrabold tabular-nums text-slate-900">
                    {formatCurrency(order.total)}
                  </div>
                  <div className="text-[11px] text-slate-400">
                    {order.rider_id ? `Rider ${formatShortId(order.rider_id)}` : 'Unassigned'}
                  </div>
                </div>
                <ChevronRight className="h-4 w-4 text-slate-300 transition group-hover:translate-x-0.5 group-hover:text-tomato-500" />
              </div>
            </Link>
          ))}
        </div>
      )}
    </div>
  );
}
