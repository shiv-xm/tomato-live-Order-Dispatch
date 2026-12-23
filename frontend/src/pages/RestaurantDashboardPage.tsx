import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { CheckCircle2, ChefHat, CreditCard, PackageCheck, RefreshCw } from 'lucide-react';
import { PaymentWebhookModal } from '../components/PaymentWebhookModal';
import { OrderStatusBadge, PaymentBadge } from '../components/StatusBadge';
import { useToast } from '../components/Toast';
import { useAuth } from '../context/AuthContext';
import { api } from '../lib/api';
import { formatCurrency, formatShortId, formatTimeAgo } from '../lib/format';
import type { OrderResponse, OrderStatus } from '../types/api';

const COLUMNS: Array<{ status: OrderStatus; title: string; accent: string }> = [
  { status: 'PLACED', title: 'Incoming (Placed)', accent: 'border-t-sky-500' },
  { status: 'ACCEPTED', title: 'Preparing (Accepted)', accent: 'border-t-indigo-500' },
  { status: 'READY', title: 'Ready · Dispatching', accent: 'border-t-amber-500' },
  { status: 'PICKED_UP', title: 'Out for Delivery', accent: 'border-t-orange-500' },
];

export function RestaurantDashboardPage() {
  const { session } = useAuth();
  const toast = useToast();
  const [orders, setOrders] = useState<OrderResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [webhookOrder, setWebhookOrder] = useState<OrderResponse | null>(null);

  const load = useCallback(async (quiet = false) => {
    if (!session) return;
    if (!quiet) setLoading(true);
    try {
      const data = await api.listOrders(session.token);
      setOrders(data);
    } catch (err) {
      if (!quiet) toast.error(err instanceof Error ? err.message : 'Failed to load kitchen orders');
    } finally {
      if (!quiet) setLoading(false);
    }
  }, [session, toast]);

  useEffect(() => {
    load();
    const timer = window.setInterval(() => load(true), 5000);
    return () => window.clearInterval(timer);
  }, [load]);

  const transition = async (orderId: string, status: OrderStatus) => {
    if (!session) return;
    setBusyId(orderId);
    try {
      await api.updateOrderStatus(session.token, orderId, { status });
      toast.success(
        status === 'READY'
          ? 'Marked READY — outbox event queued for RabbitMQ rider dispatch!'
          : `Order updated to ${status}`
      );
      await load(true);
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Update failed');
    } finally {
      setBusyId(null);
    }
  };

  if (!session || session.role !== 'RESTAURANT') {
    return (
      <div className="rounded-3xl border border-dashed border-slate-300 bg-white p-12 text-center">
        <ChefHat className="mx-auto h-10 w-10 text-slate-300" />
        <h2 className="mt-3 text-base font-bold text-slate-900">Restaurant Kitchen Board</h2>
        <p className="mt-1 text-sm text-slate-500">
          Sign in or switch to a <span className="font-bold">RESTAURANT</span> session to manage live orders.
        </p>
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
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-extrabold tracking-tight text-slate-900">
            Kitchen Board
          </h1>
          <p className="text-sm text-slate-500">
            Accept paid orders and mark them Ready to trigger async RabbitMQ dispatch. Auto-refreshes every 5s.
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

      {/* Kanban */}
      <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-4">
        {COLUMNS.map((col) => {
          const colOrders = orders.filter((o) => o.status === col.status);
          return (
            <div
              key={col.status}
              className={`flex flex-col rounded-2xl border border-slate-200 border-t-4 ${col.accent} bg-slate-50/70`}
            >
              <div className="flex items-center justify-between px-4 py-3">
                <h2 className="text-xs font-extrabold uppercase tracking-wider text-slate-700">
                  {col.title}
                </h2>
                <span className="rounded-full bg-white px-2 py-0.5 text-xs font-bold text-slate-700 ring-1 ring-slate-200">
                  {colOrders.length}
                </span>
              </div>

              <div className="flex flex-1 flex-col gap-3 p-3 pt-0">
                {colOrders.length === 0 ? (
                  <div className="rounded-xl border border-dashed border-slate-200 bg-white/60 p-6 text-center text-xs text-slate-400">
                    No orders
                  </div>
                ) : (
                  colOrders.map((order) => (
                    <div
                      key={order.id}
                      className="rounded-2xl border border-slate-200 bg-white p-4 shadow-card"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <Link
                          to={`/orders/${order.id}`}
                          className="font-mono text-xs font-bold text-tomato-600 hover:underline"
                        >
                          #{formatShortId(order.id)}
                        </Link>
                        <span className="text-[11px] font-medium text-slate-400">
                          {formatTimeAgo(order.created_at)}
                        </span>
                      </div>

                      <div className="mt-2">
                        <PaymentBadge paid={Boolean(order.payment_completed_at)} />
                      </div>

                      <ul className="mt-3 space-y-1 text-xs text-slate-700">
                        {order.items.map((item) => (
                          <li key={item.id} className="font-semibold">
                            {item.quantity}× {item.item_name}
                          </li>
                        ))}
                      </ul>

                      <div className="mt-3 flex items-center justify-between border-t border-slate-100 pt-2.5 text-xs">
                        <span className="font-extrabold tabular-nums text-slate-900">
                          {formatCurrency(order.total)}
                        </span>
                        <span className="font-mono text-[10px] text-slate-400">
                          {order.rider_id ? `Rider ${formatShortId(order.rider_id)}` : 'No rider'}
                        </span>
                      </div>

                      <div className="mt-3 flex flex-col gap-1.5">
                        {col.status === 'PLACED' && !order.payment_completed_at && (
                          <button
                            type="button"
                            onClick={() => setWebhookOrder(order)}
                            className="inline-flex w-full items-center justify-center gap-1.5 rounded-xl border border-emerald-200 bg-emerald-50 py-1.5 text-xs font-bold text-emerald-700 hover:bg-emerald-100"
                          >
                            <CreditCard className="h-3.5 w-3.5" /> Pay Webhook (Dev)
                          </button>
                        )}
                        {col.status === 'PLACED' && (
                          <button
                            type="button"
                            disabled={busyId === order.id || !order.payment_completed_at}
                            onClick={() => transition(order.id, 'ACCEPTED')}
                            className="inline-flex w-full items-center justify-center gap-1.5 rounded-xl bg-indigo-600 py-2 text-xs font-bold text-white hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-45"
                          >
                            <CheckCircle2 className="h-3.5 w-3.5" /> Accept Order
                          </button>
                        )}
                        {col.status === 'ACCEPTED' && (
                          <button
                            type="button"
                            disabled={busyId === order.id}
                            onClick={() => transition(order.id, 'READY')}
                            className="inline-flex w-full items-center justify-center gap-1.5 rounded-xl bg-amber-500 py-2 text-xs font-bold text-white hover:bg-amber-600 disabled:opacity-50"
                          >
                            <PackageCheck className="h-3.5 w-3.5" /> Mark Ready
                          </button>
                        )}
                      </div>
                    </div>
                  ))
                )}
              </div>
            </div>
          );
        })}
      </div>

      {/* Recent completed/cancelled */}
      <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
        <h3 className="text-sm font-bold text-slate-900">Recently Completed &amp; Cancelled</h3>
        <div className="mt-3 divide-y divide-slate-100">
          {orders
            .filter((o) => o.status === 'DELIVERED' || o.status === 'CANCELLED')
            .slice(0, 6)
            .map((order) => (
              <Link
                key={order.id}
                to={`/orders/${order.id}`}
                className="flex items-center justify-between py-2.5 text-xs hover:bg-slate-50 rounded-lg px-2"
              >
                <div className="flex items-center gap-2.5">
                  <span className="font-mono font-bold text-slate-500">#{formatShortId(order.id)}</span>
                  <OrderStatusBadge status={order.status} />
                  <span className="text-slate-600 truncate max-w-xs">
                    {order.items.map((i) => `${i.quantity}× ${i.item_name}`).join(', ')}
                  </span>
                </div>
                <span className="font-bold tabular-nums text-slate-900">
                  {formatCurrency(order.total)}
                </span>
              </Link>
            ))}
          {orders.filter((o) => o.status === 'DELIVERED' || o.status === 'CANCELLED').length === 0 && (
            <p className="py-4 text-xs text-slate-400">No completed or cancelled orders yet.</p>
          )}
        </div>
      </div>

      {webhookOrder && (
        <PaymentWebhookModal
          order={webhookOrder}
          onClose={() => setWebhookOrder(null)}
          onSuccess={() => load(true)}
        />
      )}
    </div>
  );
}
