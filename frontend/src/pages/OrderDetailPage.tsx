import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  Activity,
  ArrowLeft,
  CheckCircle2,
  Clock,
  CreditCard,
  MapPin,
  PackageCheck,
  Radio,
  RefreshCw,
  Truck,
  XCircle,
} from 'lucide-react';
import { MapView, type MapMarker } from '../components/MapView';
import { PaymentWebhookModal } from '../components/PaymentWebhookModal';
import { OrderStatusBadge, PaymentBadge } from '../components/StatusBadge';
import { SupportChatPanel } from '../components/SupportChatPanel';
import { useToast } from '../components/Toast';
import { useAuth } from '../context/AuthContext';
import { useOrderTracking } from '../hooks/useOrderTracking';
import { api } from '../lib/api';
import {
  formatCurrency,
  formatDateTime,
  formatShortId,
  ORDER_STATUS_META,
} from '../lib/format';
import type { OrderResponse, OrderStatus, RestaurantResponse } from '../types/api';

const TIMELINE_STEPS: Array<{ status: OrderStatus; label: string }> = [
  { status: 'PLACED', label: 'Placed' },
  { status: 'ACCEPTED', label: 'Accepted' },
  { status: 'READY', label: 'Ready' },
  { status: 'PICKED_UP', label: 'Picked Up' },
  { status: 'DELIVERED', label: 'Delivered' },
];

export function OrderDetailPage() {
  const { id } = useParams<{ id: string }>();
  const { session } = useAuth();
  const toast = useToast();

  const [order, setOrder] = useState<OrderResponse | null>(null);
  const [restaurant, setRestaurant] = useState<RestaurantResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [actionLoading, setActionLoading] = useState(false);
  const [paymentModalOpen, setPaymentModalOpen] = useState(false);
  const [cancelReason, setCancelReason] = useState('');
  const [showCancelBox, setShowCancelBox] = useState(false);

  const loadOrder = useCallback(async () => {
    if (!id || !session) return;
    setLoading(true);
    setError(null);
    try {
      const o = await api.getOrder(session.token, id);
      setOrder(o);
      try {
        const r = await api.getRestaurant(o.restaurant_id);
        setRestaurant(r);
      } catch {
        // non-fatal
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to load order');
    } finally {
      setLoading(false);
    }
  }, [id, session]);

  useEffect(() => {
    loadOrder();
  }, [loadOrder]);

  // Real-time SSE stream
  const tracking = useOrderTracking(
    id,
    session?.token,
    Boolean(id && session)
  );

  // When SSE broadcasts a new order status, refresh full order snapshot
  useEffect(() => {
    if (!tracking.status || !order) return;
    if (tracking.status !== order.status || (tracking.riderId && tracking.riderId !== order.rider_id)) {
      loadOrder();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tracking.status, tracking.riderId]);

  const performTransition = async (target: OrderStatus, reason?: string) => {
    if (!session || !order) return;
    setActionLoading(true);
    try {
      const updated = await api.updateOrderStatus(session.token, order.id, {
        status: target,
        reason,
      });
      setOrder(updated);
      setShowCancelBox(false);
      toast.success(`Order status updated to ${ORDER_STATUS_META[target].label}`);
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Status update failed');
    } finally {
      setActionLoading(false);
    }
  };

  const effectiveStatus = tracking.status ?? order?.status ?? 'PLACED';
  const currentStep = ORDER_STATUS_META[effectiveStatus].step;
  const isTerminal = effectiveStatus === 'DELIVERED' || effectiveStatus === 'CANCELLED';

  const mapMarkers: MapMarker[] = useMemo(() => {
    const list: MapMarker[] = [];
    if (restaurant) {
      list.push({
        id: 'rest',
        lat: restaurant.latitude,
        lng: restaurant.longitude,
        kind: 'restaurant',
        label: restaurant.name,
        sublabel: 'Pickup Restaurant',
      });
    }
    if (order) {
      list.push({
        id: 'cust',
        lat: order.delivery_latitude,
        lng: order.delivery_longitude,
        kind: 'customer',
        label: 'Delivery Address',
        sublabel: order.delivery_address,
      });
    }
    if (tracking.riderLocation) {
      list.push({
        id: 'rider',
        lat: tracking.riderLocation.latitude,
        lng: tracking.riderLocation.longitude,
        kind: 'rider',
        label: `Rider ${formatShortId(tracking.riderId ?? order?.rider_id)}`,
        sublabel:
          tracking.etaMinutes !== null ? `ETA ~${tracking.etaMinutes} min` : 'Live GPS position',
      });
    }
    return list;
  }, [restaurant, order, tracking.riderLocation, tracking.riderId, tracking.etaMinutes]);

  const polyline = useMemo(() => {
    const pts: Array<[number, number]> = [];
    if (restaurant) pts.push([restaurant.latitude, restaurant.longitude]);
    if (tracking.riderLocation) {
      pts.push([tracking.riderLocation.latitude, tracking.riderLocation.longitude]);
    }
    if (order) pts.push([order.delivery_latitude, order.delivery_longitude]);
    return pts;
  }, [restaurant, order, tracking.riderLocation]);

  if (!session) {
    return (
      <div className="rounded-3xl border border-dashed border-slate-300 bg-white p-12 text-center">
        <p className="text-sm font-semibold text-slate-600">Sign in to track this order.</p>
        <Link
          to="/auth"
          className="mt-4 inline-flex rounded-xl bg-tomato-500 px-5 py-2.5 text-sm font-bold text-white"
        >
          Sign In
        </Link>
      </div>
    );
  }

  if (loading && !order) {
    return <div className="h-96 animate-pulse rounded-3xl border border-slate-200 bg-white" />;
  }

  if (error || !order) {
    return (
      <div className="rounded-3xl border border-rose-200 bg-rose-50 p-8 text-center">
        <p className="text-sm font-bold text-rose-700">{error || 'Order not found'}</p>
        <Link
          to="/orders"
          className="mt-4 inline-flex items-center gap-1.5 rounded-xl bg-white px-4 py-2 text-sm font-bold text-slate-700 shadow-sm"
        >
          <ArrowLeft className="h-4 w-4" /> Back to orders
        </Link>
      </div>
    );
  }

  const canCancel =
    !isTerminal &&
    effectiveStatus !== 'PICKED_UP' &&
    ((session.role === 'CUSTOMER' && order.customer_id === session.actorId) ||
      session.role === 'ADMIN');

  const canAccept =
    session.role === 'RESTAURANT' &&
    order.restaurant_id === session.actorId &&
    effectiveStatus === 'PLACED';

  const canMarkReady =
    session.role === 'RESTAURANT' &&
    order.restaurant_id === session.actorId &&
    effectiveStatus === 'ACCEPTED';

  const canPickUp =
    session.role === 'RIDER' &&
    order.rider_id === session.actorId &&
    effectiveStatus === 'READY';

  const canDeliver =
    session.role === 'RIDER' &&
    order.rider_id === session.actorId &&
    effectiveStatus === 'PICKED_UP';

  return (
    <div className="space-y-6">
      {/* Top nav & header */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <Link
            to="/orders"
            className="inline-flex h-9 w-9 items-center justify-center rounded-xl border border-slate-200 bg-white text-slate-600 shadow-sm hover:bg-slate-50"
          >
            <ArrowLeft className="h-4 w-4" />
          </Link>
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <h1 className="text-xl font-extrabold tracking-tight text-slate-900">
                Order <span className="font-mono text-slate-500">#{formatShortId(order.id)}</span>
              </h1>
              <OrderStatusBadge status={effectiveStatus} />
              <PaymentBadge paid={Boolean(order.payment_completed_at)} />
            </div>
            <p className="mt-0.5 text-xs text-slate-500">
              {restaurant?.name ?? 'Restaurant'} · Placed {formatDateTime(order.created_at)}
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2">
          <span
            className={`inline-flex items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-bold ${
              tracking.connected
                ? 'border-emerald-200 bg-emerald-50 text-emerald-700'
                : isTerminal
                  ? 'border-slate-200 bg-slate-100 text-slate-600'
                  : 'border-amber-200 bg-amber-50 text-amber-700'
            }`}
          >
            <Radio className={`h-3.5 w-3.5 ${tracking.connected ? 'animate-pulse' : ''}`} />
            {tracking.connected
              ? 'SSE Live'
              : isTerminal
                ? 'Completed'
                : tracking.reconnecting
                  ? 'Reconnecting…'
                  : 'Connecting…'}
          </span>
          <button
            type="button"
            onClick={loadOrder}
            className="rounded-xl border border-slate-200 bg-white p-2 text-slate-500 hover:bg-slate-50 hover:text-slate-800"
            title="Refresh order"
          >
            <RefreshCw className="h-4 w-4" />
          </button>
        </div>
      </div>

      {/* Status Timeline */}
      <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
        {effectiveStatus === 'CANCELLED' ? (
          <div className="flex items-center gap-3 rounded-xl border border-rose-200 bg-rose-50 p-4 text-rose-800">
            <XCircle className="h-6 w-6 shrink-0 text-rose-600" />
            <div>
              <div className="text-sm font-bold">Order Cancelled</div>
              <div className="text-xs text-rose-700">
                {order.cancellation_reason || 'No reason provided'} ·{' '}
                {formatDateTime(order.cancelled_at)}
              </div>
            </div>
          </div>
        ) : (
          <div className="flex items-center justify-between gap-2 overflow-x-auto pb-1">
            {TIMELINE_STEPS.map((step, idx) => {
              const done = currentStep > idx || effectiveStatus === 'DELIVERED';
              const active = currentStep === idx && effectiveStatus !== 'DELIVERED';
              return (
                <div key={step.status} className="flex flex-1 items-center gap-2 min-w-[90px]">
                  <div className="flex flex-col items-center text-center w-full">
                    <div
                      className={`flex h-9 w-9 items-center justify-center rounded-full border-2 text-xs font-extrabold transition ${
                        done
                          ? 'border-emerald-500 bg-emerald-500 text-white'
                          : active
                            ? 'border-tomato-500 bg-tomato-50 text-tomato-600 ring-4 ring-tomato-100'
                            : 'border-slate-200 bg-white text-slate-400'
                      }`}
                    >
                      {done ? <CheckCircle2 className="h-4 w-4" /> : idx + 1}
                    </div>
                    <span
                      className={`mt-2 text-xs font-bold ${
                        done || active ? 'text-slate-900' : 'text-slate-400'
                      }`}
                    >
                      {step.label}
                    </span>
                  </div>
                  {idx < TIMELINE_STEPS.length - 1 && (
                    <div
                      className={`h-1 flex-1 rounded-full ${
                        currentStep > idx ? 'bg-emerald-500' : 'bg-slate-200'
                      }`}
                    />
                  )}
                </div>
              );
            })}
          </div>
        )}

        {/* Contextual Action Strip */}
        <div className="mt-5 flex flex-wrap items-center gap-2.5 border-t border-slate-100 pt-4">
          {!order.payment_completed_at && !isTerminal && (
            <button
              type="button"
              onClick={() => setPaymentModalOpen(true)}
              className="inline-flex items-center gap-1.5 rounded-xl bg-emerald-600 px-4 py-2 text-xs font-bold text-white shadow-sm hover:bg-emerald-700"
            >
              <CreditCard className="h-4 w-4" />
              Simulate Payment Webhook
            </button>
          )}

          {canAccept && (
            <button
              type="button"
              disabled={actionLoading || !order.payment_completed_at}
              onClick={() => performTransition('ACCEPTED')}
              className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-4 py-2 text-xs font-bold text-white shadow-sm hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
              title={!order.payment_completed_at ? 'Payment must succeed before accepting' : ''}
            >
              <CheckCircle2 className="h-4 w-4" />
              Accept Order
            </button>
          )}

          {canMarkReady && (
            <button
              type="button"
              disabled={actionLoading}
              onClick={() => performTransition('READY')}
              className="inline-flex items-center gap-1.5 rounded-xl bg-amber-500 px-4 py-2 text-xs font-bold text-white shadow-sm hover:bg-amber-600 disabled:opacity-50"
            >
              <PackageCheck className="h-4 w-4" />
              Mark Ready (Dispatch Rider)
            </button>
          )}

          {canPickUp && (
            <button
              type="button"
              disabled={actionLoading}
              onClick={() => performTransition('PICKED_UP')}
              className="inline-flex items-center gap-1.5 rounded-xl bg-orange-500 px-4 py-2 text-xs font-bold text-white shadow-sm hover:bg-orange-600 disabled:opacity-50"
            >
              <Truck className="h-4 w-4" />
              Confirm Pickup
            </button>
          )}

          {canDeliver && (
            <button
              type="button"
              disabled={actionLoading}
              onClick={() => performTransition('DELIVERED')}
              className="inline-flex items-center gap-1.5 rounded-xl bg-emerald-600 px-4 py-2 text-xs font-bold text-white shadow-sm hover:bg-emerald-700 disabled:opacity-50"
            >
              <CheckCircle2 className="h-4 w-4" />
              Mark Delivered
            </button>
          )}

          {canCancel && (
            <button
              type="button"
              disabled={actionLoading}
              onClick={() => setShowCancelBox((v) => !v)}
              className="ml-auto inline-flex items-center gap-1.5 rounded-xl border border-rose-200 bg-white px-4 py-2 text-xs font-bold text-rose-600 hover:bg-rose-50"
            >
              <XCircle className="h-4 w-4" />
              Cancel Order
            </button>
          )}
        </div>

        {showCancelBox && (
          <div className="mt-3 flex flex-col gap-2 rounded-xl border border-rose-200 bg-rose-50/70 p-3 sm:flex-row">
            <input
              type="text"
              value={cancelReason}
              onChange={(e) => setCancelReason(e.target.value)}
              placeholder="Optional cancellation reason…"
              className="flex-1 rounded-lg border border-rose-200 bg-white px-3 py-1.5 text-xs focus:outline-none"
            />
            <button
              type="button"
              disabled={actionLoading}
              onClick={() => performTransition('CANCELLED', cancelReason || undefined)}
              className="rounded-lg bg-rose-600 px-4 py-1.5 text-xs font-bold text-white hover:bg-rose-700"
            >
              Confirm Cancel
            </button>
          </div>
        )}
      </div>

      {/* Main 2-column grid */}
      <div className="grid gap-6 lg:grid-cols-12">
        {/* Left: Live Map + SSE Events */}
        <div className="space-y-5 lg:col-span-7">
          <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-card">
            <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <MapPin className="h-4 w-4 text-tomato-500" />
                <h2 className="text-sm font-bold text-slate-900">Live Tracking Map</h2>
              </div>
              {tracking.etaMinutes !== null && !isTerminal && (
                <span className="inline-flex items-center gap-1.5 rounded-full bg-tomato-50 px-3 py-1 text-xs font-bold text-tomato-700">
                  <Clock className="h-3.5 w-3.5" />
                  ETA ~{tracking.etaMinutes} min
                </span>
              )}
            </div>

            <MapView
              center={[order.delivery_latitude, order.delivery_longitude]}
              zoom={13}
              heightClass="h-80"
              markers={mapMarkers}
              polyline={polyline}
            />

            <div className="mt-3 grid gap-2 text-xs sm:grid-cols-3">
              <div className="rounded-xl bg-slate-50 px-3 py-2">
                <span className="block text-[10px] font-bold uppercase tracking-wider text-slate-400">
                  Restaurant
                </span>
                <span className="font-semibold text-slate-800 truncate block">
                  {restaurant?.name ?? formatShortId(order.restaurant_id)}
                </span>
              </div>
              <div className="rounded-xl bg-slate-50 px-3 py-2">
                <span className="block text-[10px] font-bold uppercase tracking-wider text-slate-400">
                  Assigned Rider
                </span>
                <span className="font-mono font-semibold text-slate-800">
                  {order.rider_id ? formatShortId(order.rider_id) : 'Awaiting dispatch'}
                </span>
              </div>
              <div className="rounded-xl bg-slate-50 px-3 py-2">
                <span className="block text-[10px] font-bold uppercase tracking-wider text-slate-400">
                  Rider GPS
                </span>
                <span className="font-mono font-semibold text-slate-800">
                  {tracking.riderLocation
                    ? `${tracking.riderLocation.latitude.toFixed(4)}, ${tracking.riderLocation.longitude.toFixed(4)}`
                    : 'No ping yet'}
                </span>
              </div>
            </div>
          </div>

          {/* SSE Live Event Log */}
          <div className="rounded-2xl border border-slate-200 bg-white shadow-card">
            <div className="flex items-center justify-between border-b border-slate-100 px-5 py-3">
              <div className="flex items-center gap-2">
                <Activity className="h-4 w-4 text-emerald-500" />
                <h3 className="text-sm font-bold text-slate-900">Real-Time SSE Event Stream</h3>
              </div>
              <span className="text-[11px] font-semibold text-slate-400">
                {tracking.events.length} events
              </span>
            </div>
            <div className="max-h-56 overflow-y-auto divide-y divide-slate-100">
              {tracking.events.length === 0 ? (
                <div className="p-6 text-center text-xs text-slate-400">
                  Waiting for server-sent events from <code className="font-mono">/api/orders/{formatShortId(order.id)}/track</code>…
                </div>
              ) : (
                tracking.events.map((ev) => (
                  <div key={ev.id} className="px-5 py-2.5 text-xs">
                    <div className="flex items-center justify-between gap-2">
                      <span className="rounded bg-slate-100 px-2 py-0.5 font-mono font-bold text-slate-700">
                        {ev.event}
                      </span>
                      <span className="font-mono text-[10px] text-slate-400">
                        {new Date(ev.timestamp).toLocaleTimeString()}
                      </span>
                    </div>
                    <pre className="mt-1 overflow-x-auto font-mono text-[10px] text-slate-500">
                      {JSON.stringify(ev.data)}
                    </pre>
                  </div>
                ))
              )}
            </div>
          </div>
        </div>

        {/* Right: Receipt + AI Support */}
        <div className="space-y-5 lg:col-span-5">
          <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
            <h3 className="text-sm font-bold text-slate-900">Order Receipt</h3>
            <p className="mt-0.5 text-xs text-slate-500">{order.delivery_address}</p>

            <div className="mt-4 divide-y divide-slate-100">
              {order.items.map((item) => (
                <div key={item.id} className="flex items-center justify-between py-2 text-xs">
                  <span className="font-semibold text-slate-800">
                    {item.quantity}× {item.item_name}
                  </span>
                  <span className="font-bold tabular-nums text-slate-900">
                    {formatCurrency(item.quantity * Number(item.unit_price))}
                  </span>
                </div>
              ))}
            </div>

            <div className="mt-3 flex items-center justify-between border-t border-slate-200 pt-3 text-base font-extrabold text-slate-900">
              <span>Total</span>
              <span className="tabular-nums">{formatCurrency(order.total)}</span>
            </div>

            <div className="mt-4 grid grid-cols-2 gap-2 text-[11px] text-slate-500">
              <div>
                <span className="block font-semibold text-slate-400">Paid</span>
                {formatDateTime(order.payment_completed_at)}
              </div>
              <div>
                <span className="block font-semibold text-slate-400">Accepted</span>
                {formatDateTime(order.accepted_at)}
              </div>
              <div>
                <span className="block font-semibold text-slate-400">Ready</span>
                {formatDateTime(order.ready_at)}
              </div>
              <div>
                <span className="block font-semibold text-slate-400">Picked Up</span>
                {formatDateTime(order.picked_up_at)}
              </div>
              <div className="col-span-2">
                <span className="block font-semibold text-slate-400">Delivered</span>
                {formatDateTime(order.delivered_at)}
              </div>
            </div>
          </div>

          {/* Grounded AI Support */}
          <SupportChatPanel orderId={order.id} token={session.token} />
        </div>
      </div>

      {paymentModalOpen && (
        <PaymentWebhookModal
          order={order}
          onClose={() => setPaymentModalOpen(false)}
          onSuccess={loadOrder}
        />
      )}
    </div>
  );
}
