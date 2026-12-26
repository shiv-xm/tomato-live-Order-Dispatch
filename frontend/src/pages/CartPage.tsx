import React, { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { KeyRound, Minus, Plus, RefreshCw, ShoppingBag, Trash2 } from 'lucide-react';
import { MapView } from '../components/MapView';
import { useToast } from '../components/Toast';
import { useAuth } from '../context/AuthContext';
import { useCart } from '../context/CartContext';
import { api, ApiError } from '../lib/api';
import { createUuid, formatCurrency } from '../lib/format';

export function CartPage() {
  const { session } = useAuth();
  const { restaurant, items, subtotal, updateQuantity, removeItem, clearCart } = useCart();
  const toast = useToast();
  const navigate = useNavigate();

  const [address, setAddress] = useState('123 Marine Drive, Mumbai');
  const [lat, setLat] = useState(() => (restaurant ? Number((restaurant.latitude + 0.008).toFixed(6)) : 19.086));
  const [lng, setLng] = useState(() => (restaurant ? Number((restaurant.longitude + 0.008).toFixed(6)) : 72.8877));
  const [idempotencyKey, setIdempotencyKey] = useState(() => `order-${createUuid()}`);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  if (!restaurant || items.length === 0) {
    return (
      <div className="mx-auto max-w-xl rounded-3xl border border-dashed border-slate-300 bg-white p-12 text-center">
        <div className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-slate-100 text-slate-400">
          <ShoppingBag className="h-7 w-7" />
        </div>
        <h2 className="mt-4 text-lg font-extrabold text-slate-900">Your cart is empty</h2>
        <p className="mt-1 text-sm text-slate-500">
          Browse active restaurants and add delicious items to place an order.
        </p>
        <Link
          to="/"
          className="mt-5 inline-flex rounded-xl bg-tomato-500 px-5 py-2.5 text-sm font-bold text-white shadow-sm hover:bg-tomato-600"
        >
          Explore Restaurants
        </Link>
      </div>
    );
  }

  const handleCheckout = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!session) {
      navigate('/auth', {
        state: { from: '/cart', reason: 'Please sign in as a Customer to place your order.' },
      });
      return;
    }
    if (session.role !== 'CUSTOMER') {
      setError('Only CUSTOMER accounts can place orders. Switch to a Customer session first.');
      return;
    }

    setSubmitting(true);
    setError(null);
    try {
      const { order, replayed } = await api.createOrder(
        session.token,
        {
          restaurant_id: restaurant.id,
          items,
          delivery_latitude: lat,
          delivery_longitude: lng,
          delivery_address: address.trim(),
        },
        idempotencyKey.trim() || undefined
      );
      clearCart();
      toast.success(
        replayed
          ? 'Idempotent replay returned existing order!'
          : `Order placed! Total verified: ${formatCurrency(order.total)}`
      );
      navigate(`/orders/${order.id}`);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        toast.error('Session expired or invalid. Please sign in again — your cart is saved.');
        navigate('/auth', {
          state: {
            from: '/cart',
            reason: 'Your previous token expired or was invalidated. Sign in to complete checkout.',
          },
        });
        return;
      }
      setError(err instanceof Error ? err.message : 'Failed to place order');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="mx-auto max-w-5xl space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-extrabold tracking-tight text-slate-900">
            Checkout
          </h1>
          <p className="text-sm text-slate-500">
            Ordering from <span className="font-bold text-slate-800">{restaurant.name}</span>
          </p>
        </div>
        <button
          type="button"
          onClick={clearCart}
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 px-3 py-1.5 text-xs font-bold text-slate-600 hover:bg-rose-50 hover:text-rose-600"
        >
          <Trash2 className="h-3.5 w-3.5" /> Clear Cart
        </button>
      </div>

      <form onSubmit={handleCheckout} className="grid gap-6 lg:grid-cols-12">
        {/* Left: Items & Delivery Location */}
        <div className="space-y-5 lg:col-span-7">
          <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
            <h2 className="text-sm font-bold text-slate-900">Order Items</h2>
            <div className="mt-3 divide-y divide-slate-100">
              {items.map((item) => (
                <div key={item.item_name} className="flex items-center justify-between gap-3 py-3">
                  <div className="min-w-0 flex-1">
                    <div className="truncate text-sm font-bold text-slate-900">{item.item_name}</div>
                    <div className="text-xs tabular-nums text-slate-500">
                      {formatCurrency(item.unit_price)} each
                    </div>
                  </div>
                  <div className="flex items-center gap-3">
                    <div className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-slate-50 px-1.5 py-1">
                      <button
                        type="button"
                        onClick={() => updateQuantity(item.item_name, -1)}
                        className="rounded-lg p-1 text-slate-600 hover:bg-white"
                      >
                        <Minus className="h-3 w-3" />
                      </button>
                      <span className="min-w-[20px] text-center text-xs font-bold tabular-nums">
                        {item.quantity}
                      </span>
                      <button
                        type="button"
                        onClick={() => updateQuantity(item.item_name, 1)}
                        className="rounded-lg p-1 text-slate-600 hover:bg-white"
                      >
                        <Plus className="h-3 w-3" />
                      </button>
                    </div>
                    <span className="w-20 text-right text-sm font-bold tabular-nums text-slate-900">
                      {formatCurrency(item.unit_price * item.quantity)}
                    </span>
                    <button
                      type="button"
                      onClick={() => removeItem(item.item_name)}
                      className="rounded-lg p-1 text-slate-400 hover:bg-rose-50 hover:text-rose-600"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          </div>

          <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
            <h2 className="text-sm font-bold text-slate-900">Delivery Location</h2>
            <div className="mt-3 space-y-3">
              <div>
                <label className="mb-1 block text-xs font-semibold text-slate-700">
                  Full Delivery Address
                </label>
                <input
                  type="text"
                  value={address}
                  onChange={(e) => setAddress(e.target.value)}
                  className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                  required
                />
              </div>

              <MapView
                center={[lat, lng]}
                zoom={13}
                heightClass="h-56"
                markers={[
                  {
                    id: 'rest',
                    lat: restaurant.latitude,
                    lng: restaurant.longitude,
                    kind: 'restaurant',
                    label: restaurant.name,
                  },
                  {
                    id: 'drop',
                    lat,
                    lng,
                    kind: 'customer',
                    label: 'Delivery Drop-off',
                  },
                ]}
                polyline={[
                  [restaurant.latitude, restaurant.longitude],
                  [lat, lng],
                ]}
                onPickLocation={(newLat, newLng) => {
                  setLat(newLat);
                  setLng(newLng);
                }}
              />
              <div className="grid grid-cols-2 gap-3 text-xs font-mono text-slate-500">
                <div className="rounded-lg bg-slate-50 px-3 py-1.5">Lat: {lat.toFixed(6)}</div>
                <div className="rounded-lg bg-slate-50 px-3 py-1.5">Lng: {lng.toFixed(6)}</div>
              </div>
            </div>
          </div>
        </div>

        {/* Right: Summary & Idempotency */}
        <div className="space-y-4 lg:col-span-5">
          <div className="sticky top-20 rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
            <h2 className="text-sm font-bold text-slate-900">Order Summary</h2>
            <div className="mt-4 space-y-2 text-sm">
              <div className="flex justify-between text-slate-600">
                <span>Items Subtotal</span>
                <span className="font-semibold tabular-nums text-slate-900">
                  {formatCurrency(subtotal)}
                </span>
              </div>
              <div className="flex justify-between text-slate-600">
                <span>Delivery Fee</span>
                <span className="font-semibold text-emerald-600">Free</span>
              </div>
              <div className="flex justify-between border-t border-slate-100 pt-3 text-base font-extrabold text-slate-900">
                <span>Total</span>
                <span className="tabular-nums">{formatCurrency(subtotal)}</span>
              </div>
              <p className="text-[11px] text-slate-400">
                Final total is strictly recomputed server-side inside PostgreSQL.
              </p>
            </div>

            <div className="mt-5 rounded-xl border border-slate-200 bg-slate-50 p-3">
              <div className="flex items-center justify-between">
                <label className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wider text-slate-600">
                  <KeyRound className="h-3.5 w-3.5" />
                  Idempotency-Key
                </label>
                <button
                  type="button"
                  onClick={() => setIdempotencyKey(`order-${createUuid()}`)}
                  className="inline-flex items-center gap-1 text-[11px] font-semibold text-tomato-600 hover:underline"
                >
                  <RefreshCw className="h-3 w-3" /> New Key
                </button>
              </div>
              <input
                type="text"
                value={idempotencyKey}
                onChange={(e) => setIdempotencyKey(e.target.value)}
                className="mt-2 w-full rounded-lg border border-slate-200 bg-white px-2.5 py-1.5 font-mono text-[11px] text-slate-700"
              />
            </div>

            {!session && (
              <div className="mt-4 rounded-xl border border-amber-200 bg-amber-50 px-3 py-2 text-xs font-medium text-amber-800">
                Sign in as a <strong>Customer</strong> to complete checkout — your cart will be
                preserved.
              </div>
            )}

            {session && session.role !== 'CUSTOMER' && (
              <div className="mt-4 rounded-xl border border-amber-200 bg-amber-50 px-3 py-2 text-xs font-medium text-amber-800">
                Currently signed in as <strong>{session.role}</strong>. Switch to a{' '}
                <strong>CUSTOMER</strong> session in the sidebar to place orders.
              </div>
            )}

            {error && (
              <div className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs font-medium text-rose-700">
                {error}
              </div>
            )}

            <button
              type="submit"
              disabled={submitting}
              className="mt-5 w-full rounded-xl bg-tomato-500 py-3.5 text-sm font-bold text-white shadow-sm transition hover:bg-tomato-600 disabled:opacity-60"
            >
              {submitting
                ? 'Placing Order…'
                : session
                  ? `Place Order · ${formatCurrency(subtotal)}`
                  : 'Sign In to Place Order'}
            </button>
          </div>
        </div>
      </form>
    </div>
  );
}
