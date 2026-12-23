import { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Bike,
  CheckCircle2,
  Navigation,
  Radio,
  RefreshCw,
  Send,
  Truck,
  XCircle,
} from 'lucide-react';
import { MapView } from '../components/MapView';
import { OrderStatusBadge } from '../components/StatusBadge';
import { useToast } from '../components/Toast';
import { useAuth } from '../context/AuthContext';
import { api } from '../lib/api';
import { formatCurrency, formatShortId } from '../lib/format';
import type { OfferItem, OrderResponse } from '../types/api';

export function RiderDashboardPage() {
  const { session } = useAuth();
  const toast = useToast();

  const [lat, setLat] = useState(19.076);
  const [lng, setLng] = useState(72.8777);
  const [heading, setHeading] = useState(90);
  const [speed, setSpeed] = useState(25);
  const [autoPing, setAutoPing] = useState(false);
  const [simulateMove, setSimulateMove] = useState(true);
  const [lastPingAt, setLastPingAt] = useState<string | null>(null);
  const [pingLoading, setPingLoading] = useState(false);

  const [offers, setOffers] = useState<OfferItem[]>([]);
  const [orders, setOrders] = useState<OrderResponse[]>([]);
  const [busyId, setBusyId] = useState<string | null>(null);

  const coordsRef = useRef({ lat, lng, heading, speed });
  coordsRef.current = { lat, lng, heading, speed };

  const sendLocation = useCallback(
    async (overrideLat?: number, overrideLng?: number, quiet = false) => {
      if (!session?.actorId) return;
      setPingLoading(true);
      const targetLat = overrideLat ?? coordsRef.current.lat;
      const targetLng = overrideLng ?? coordsRef.current.lng;
      try {
        await api.updateRiderLocation(session.token, session.actorId, {
          latitude: targetLat,
          longitude: targetLng,
          heading: coordsRef.current.heading,
          speed: coordsRef.current.speed,
        });
        setLastPingAt(new Date().toLocaleTimeString());
        if (!quiet) toast.success('GPS location updated in Redis GEO');
      } catch (err) {
        if (!quiet) toast.error(err instanceof Error ? err.message : 'Location ping failed');
      } finally {
        setPingLoading(false);
      }
    },
    [session, toast]
  );

  const loadData = useCallback(async () => {
    if (!session?.actorId) return;
    try {
      const [offersRes, ordersRes] = await Promise.all([
        api.listRiderOffers(session.token, session.actorId),
        api.listOrders(session.token),
      ]);
      setOffers(offersRes.offers ?? []);
      setOrders(ordersRes);
    } catch {
      // silent poll retry
    }
  }, [session]);

  useEffect(() => {
    if (session?.role !== 'RIDER') return;
    loadData();
    const timer = window.setInterval(loadData, 2500);
    return () => window.clearInterval(timer);
  }, [loadData, session]);

  useEffect(() => {
    if (!autoPing || session?.role !== 'RIDER') return;
    sendLocation(undefined, undefined, true);
    const timer = window.setInterval(() => {
      let nextLat = coordsRef.current.lat;
      let nextLng = coordsRef.current.lng;
      if (simulateMove) {
        nextLat = Number((nextLat + (Math.random() - 0.35) * 0.0012).toFixed(6));
        nextLng = Number((nextLng + (Math.random() - 0.35) * 0.0012).toFixed(6));
        setLat(nextLat);
        setLng(nextLng);
      }
      sendLocation(nextLat, nextLng, true);
    }, 5000);
    return () => window.clearInterval(timer);
  }, [autoPing, simulateMove, sendLocation, session]);

  const handleOfferAction = async (offer: OfferItem, action: 'accept' | 'reject') => {
    if (!session?.actorId) return;
    setBusyId(offer.offer_id);
    try {
      if (action === 'accept') {
        await api.acceptOffer(session.token, session.actorId, offer.offer_id);
        toast.success(`Accepted offer for order #${formatShortId(offer.order_id)}!`);
      } else {
        await api.rejectOffer(session.token, session.actorId, offer.offer_id);
        toast.info('Offer rejected — order re-queued for dispatch.');
      }
      await loadData();
    } catch (err) {
      toast.error(err instanceof Error ? err.message : `Failed to ${action} offer`);
      await loadData();
    } finally {
      setBusyId(null);
    }
  };

  const handleOrderStatus = async (orderId: string, status: 'PICKED_UP' | 'DELIVERED') => {
    if (!session) return;
    setBusyId(orderId);
    try {
      await api.updateOrderStatus(session.token, orderId, { status });
      toast.success(status === 'DELIVERED' ? 'Order delivered! Capacity released.' : 'Order picked up!');
      await loadData();
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Status update failed');
    } finally {
      setBusyId(null);
    }
  };

  if (!session || session.role !== 'RIDER') {
    return (
      <div className="rounded-3xl border border-dashed border-slate-300 bg-white p-12 text-center">
        <Bike className="mx-auto h-10 w-10 text-slate-300" />
        <h2 className="mt-3 text-base font-bold text-slate-900">Rider Dispatch Console</h2>
        <p className="mt-1 text-sm text-slate-500">
          Sign in or switch to a <span className="font-bold">RIDER</span> session to broadcast GPS and accept offers.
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

  const activeDeliveries = orders.filter((o) => o.status === 'READY' || o.status === 'PICKED_UP');

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-extrabold tracking-tight text-slate-900">Rider Console</h1>
          <p className="text-sm text-slate-500">
            Rider ID: <code className="font-mono text-xs">{formatShortId(session.actorId)}</code> ·
            Offers auto-poll every 2.5s
          </p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => setAutoPing((v) => !v)}
            className={`inline-flex items-center gap-1.5 rounded-xl px-4 py-2 text-xs font-bold shadow-sm transition ${
              autoPing
                ? 'bg-emerald-600 text-white hover:bg-emerald-700'
                : 'border border-slate-200 bg-white text-slate-700 hover:bg-slate-50'
            }`}
          >
            <Radio className={`h-3.5 w-3.5 ${autoPing ? 'animate-pulse' : ''}`} />
            {autoPing ? 'Auto-Ping ON (5s)' : 'Start 5s GPS Stream'}
          </button>
          <button
            type="button"
            onClick={loadData}
            className="rounded-xl border border-slate-200 bg-white p-2 text-slate-600 hover:bg-slate-50"
          >
            <RefreshCw className="h-4 w-4" />
          </button>
        </div>
      </div>

      <div className="grid gap-6 lg:grid-cols-12">
        {/* GPS Map & Controls */}
        <div className="space-y-4 lg:col-span-7">
          <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
            <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <Navigation className="h-4 w-4 text-tomato-500" />
                <h2 className="text-sm font-bold text-slate-900">Redis GEO Location Broadcast</h2>
              </div>
              {lastPingAt && (
                <span className="text-[11px] font-semibold text-emerald-600">
                  Last ping: {lastPingAt}
                </span>
              )}
            </div>

            <MapView
              center={[lat, lng]}
              zoom={14}
              heightClass="h-72"
              fitBounds={false}
              markers={[
                { id: 'rider-self', lat, lng, kind: 'rider', label: 'Your Current Position' },
                ...activeDeliveries.map((d) => ({
                  id: `drop-${d.id}`,
                  lat: d.delivery_latitude,
                  lng: d.delivery_longitude,
                  kind: 'customer' as const,
                  label: `Order #${formatShortId(d.id)}`,
                  sublabel: d.delivery_address,
                })),
              ]}
              onPickLocation={(newLat, newLng) => {
                setLat(newLat);
                setLng(newLng);
              }}
            />

            <div className="mt-4 grid grid-cols-2 gap-3 sm:grid-cols-4">
              <div>
                <label className="mb-1 block text-[11px] font-semibold text-slate-500">Latitude</label>
                <input
                  type="number"
                  step="0.0001"
                  value={lat}
                  onChange={(e) => setLat(Number(e.target.value))}
                  className="w-full rounded-xl border border-slate-200 px-2.5 py-1.5 font-mono text-xs"
                />
              </div>
              <div>
                <label className="mb-1 block text-[11px] font-semibold text-slate-500">Longitude</label>
                <input
                  type="number"
                  step="0.0001"
                  value={lng}
                  onChange={(e) => setLng(Number(e.target.value))}
                  className="w-full rounded-xl border border-slate-200 px-2.5 py-1.5 font-mono text-xs"
                />
              </div>
              <div>
                <label className="mb-1 block text-[11px] font-semibold text-slate-500">Heading (°)</label>
                <input
                  type="number"
                  min={0}
                  max={360}
                  value={heading}
                  onChange={(e) => setHeading(Number(e.target.value))}
                  className="w-full rounded-xl border border-slate-200 px-2.5 py-1.5 font-mono text-xs"
                />
              </div>
              <div>
                <label className="mb-1 block text-[11px] font-semibold text-slate-500">Speed (km/h)</label>
                <input
                  type="number"
                  min={0}
                  max={200}
                  value={speed}
                  onChange={(e) => setSpeed(Number(e.target.value))}
                  className="w-full rounded-xl border border-slate-200 px-2.5 py-1.5 font-mono text-xs"
                />
              </div>
            </div>

            <div className="mt-4 flex flex-wrap items-center justify-between gap-3 border-t border-slate-100 pt-3">
              <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-semibold text-slate-600">
                <input
                  type="checkbox"
                  checked={simulateMove}
                  onChange={(e) => setSimulateMove(e.target.checked)}
                  className="h-4 w-4 rounded accent-emerald-600"
                />
                Simulate movement on auto-ping
              </label>
              <button
                type="button"
                disabled={pingLoading}
                onClick={() => sendLocation()}
                className="inline-flex items-center gap-1.5 rounded-xl bg-slate-900 px-4 py-2 text-xs font-bold text-white hover:bg-slate-800 disabled:opacity-60"
              >
                <Send className="h-3.5 w-3.5" />
                {pingLoading ? 'Sending…' : 'Send GPS Ping Now'}
              </button>
            </div>
          </div>
        </div>

        {/* Offers + Active Deliveries */}
        <div className="space-y-5 lg:col-span-5">
          {/* Pending Offers */}
          <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-bold text-slate-900">Incoming Dispatch Offers</h2>
              <span className="rounded-full bg-amber-50 px-2.5 py-0.5 text-xs font-bold text-amber-700 ring-1 ring-amber-200">
                {offers.length} pending
              </span>
            </div>
            <p className="mt-0.5 text-[11px] text-slate-500">
              Offers expire after 30s (checked against authoritative PostgreSQL clock).
            </p>

            <div className="mt-4 space-y-3">
              {offers.length === 0 ? (
                <div className="rounded-xl border border-dashed border-slate-200 p-6 text-center text-xs text-slate-400">
                  No pending offers right now. Make sure GPS ping was sent within 60s.
                </div>
              ) : (
                offers.map((offer) => (
                  <div
                    key={offer.offer_id}
                    className="rounded-2xl border border-amber-200 bg-amber-50/50 p-4"
                  >
                    <div className="flex items-center justify-between text-xs">
                      <span className="font-bold text-slate-900">
                        Order #{formatShortId(offer.order_id)}
                      </span>
                      <span className="font-mono text-[10px] text-amber-700">
                        offer {formatShortId(offer.offer_id)}
                      </span>
                    </div>
                    <div className="mt-3 grid grid-cols-2 gap-2">
                      <button
                        type="button"
                        disabled={busyId === offer.offer_id}
                        onClick={() => handleOfferAction(offer, 'accept')}
                        className="inline-flex items-center justify-center gap-1 rounded-xl bg-emerald-600 py-2 text-xs font-bold text-white shadow-sm hover:bg-emerald-700 disabled:opacity-50"
                      >
                        <CheckCircle2 className="h-3.5 w-3.5" /> Accept
                      </button>
                      <button
                        type="button"
                        disabled={busyId === offer.offer_id}
                        onClick={() => handleOfferAction(offer, 'reject')}
                        className="inline-flex items-center justify-center gap-1 rounded-xl border border-slate-200 bg-white py-2 text-xs font-bold text-slate-700 hover:bg-rose-50 hover:text-rose-600 disabled:opacity-50"
                      >
                        <XCircle className="h-3.5 w-3.5" /> Reject
                      </button>
                    </div>
                  </div>
                ))
              )}
            </div>
          </div>

          {/* Active Deliveries */}
          <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
            <h2 className="text-sm font-bold text-slate-900">Active Assigned Deliveries</h2>
            <div className="mt-3 space-y-3">
              {activeDeliveries.length === 0 ? (
                <div className="rounded-xl border border-dashed border-slate-200 p-6 text-center text-xs text-slate-400">
                  No active deliveries assigned.
                </div>
              ) : (
                activeDeliveries.map((order) => (
                  <div
                    key={order.id}
                    className="rounded-2xl border border-slate-200 bg-slate-50/70 p-4"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <Link
                        to={`/orders/${order.id}`}
                        className="font-mono text-xs font-bold text-tomato-600 hover:underline"
                      >
                        #{formatShortId(order.id)}
                      </Link>
                      <OrderStatusBadge status={order.status} />
                    </div>
                    <p className="mt-1.5 text-xs font-semibold text-slate-700">
                      {order.delivery_address}
                    </p>
                    <div className="mt-1 text-xs font-bold tabular-nums text-slate-900">
                      {formatCurrency(order.total)}
                    </div>
                    <div className="mt-3">
                      {order.status === 'READY' ? (
                        <button
                          type="button"
                          disabled={busyId === order.id}
                          onClick={() => handleOrderStatus(order.id, 'PICKED_UP')}
                          className="inline-flex w-full items-center justify-center gap-1.5 rounded-xl bg-orange-500 py-2 text-xs font-bold text-white hover:bg-orange-600 disabled:opacity-50"
                        >
                          <Truck className="h-3.5 w-3.5" /> Confirm Pickup
                        </button>
                      ) : (
                        <button
                          type="button"
                          disabled={busyId === order.id}
                          onClick={() => handleOrderStatus(order.id, 'DELIVERED')}
                          className="inline-flex w-full items-center justify-center gap-1.5 rounded-xl bg-emerald-600 py-2 text-xs font-bold text-white hover:bg-emerald-700 disabled:opacity-50"
                        >
                          <CheckCircle2 className="h-3.5 w-3.5" /> Mark Delivered
                        </button>
                      )}
                    </div>
                  </div>
                ))
              )}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
