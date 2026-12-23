import React, { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, MapPin, Minus, Plus, ShoppingBag, UtensilsCrossed } from 'lucide-react';
import { useToast } from '../components/Toast';
import { useCart } from '../context/CartContext';
import { api } from '../lib/api';
import { formatCurrency, SUGGESTED_MENU_ITEMS } from '../lib/format';
import type { RestaurantResponse } from '../types/api';

export function RestaurantMenuPage() {
  const { id } = useParams<{ id: string }>();
  const { restaurant: cartRest, items, itemCount, subtotal, addItem, updateQuantity } = useCart();
  const toast = useToast();

  const [restaurant, setRestaurant] = useState<RestaurantResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  // Custom item builder
  const [customName, setCustomName] = useState('');
  const [customPrice, setCustomPrice] = useState('199');
  const [customQty, setCustomQty] = useState(1);

  useEffect(() => {
    if (!id) return;
    setLoading(true);
    api
      .getRestaurant(id)
      .then(setRestaurant)
      .catch((err) => setError(err instanceof Error ? err.message : 'Restaurant not found'))
      .finally(() => setLoading(false));
  }, [id]);

  const getCartQty = (name: string) => {
    if (!restaurant || cartRest?.id !== restaurant.id) return 0;
    return items.find((i) => i.item_name.toLowerCase() === name.toLowerCase())?.quantity ?? 0;
  };

  const handleAdd = (itemName: string, unitPrice: number, qty = 1) => {
    if (!restaurant) return;
    if (cartRest && cartRest.id !== restaurant.id && items.length > 0) {
      toast.info(`Switched cart to ${restaurant.name}.`);
    }
    addItem(restaurant, { item_name: itemName, quantity: qty, unit_price: unitPrice });
    toast.success(`Added ${itemName} to cart`);
  };

  const handleAddCustom = (e: React.FormEvent) => {
    e.preventDefault();
    const price = Number(customPrice);
    if (!customName.trim() || Number.isNaN(price) || price <= 0) return;
    handleAdd(customName.trim(), price, customQty);
    setCustomName('');
    setCustomQty(1);
  };

  if (loading) {
    return <div className="h-64 animate-pulse rounded-3xl border border-slate-200 bg-white" />;
  }

  if (error || !restaurant) {
    return (
      <div className="rounded-3xl border border-rose-200 bg-rose-50 p-8 text-center">
        <p className="text-sm font-bold text-rose-700">{error || 'Restaurant not found'}</p>
        <Link
          to="/"
          className="mt-4 inline-flex items-center gap-1.5 rounded-xl bg-white px-4 py-2 text-sm font-bold text-slate-700 shadow-sm"
        >
          <ArrowLeft className="h-4 w-4" /> Back to restaurants
        </Link>
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <Link
        to="/"
        className="inline-flex items-center gap-1.5 text-sm font-semibold text-slate-500 hover:text-slate-900"
      >
        <ArrowLeft className="h-4 w-4" /> Back to restaurants
      </Link>

      {/* Header */}
      <div className="rounded-3xl border border-slate-200 bg-white p-6 shadow-card">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="flex items-start gap-4">
            <div className="flex h-16 w-16 shrink-0 items-center justify-center rounded-2xl bg-gradient-to-br from-tomato-500 to-orange-500 text-2xl font-extrabold text-white shadow-sm">
              {restaurant.name.slice(0, 1).toUpperCase()}
            </div>
            <div>
              <h1 className="text-2xl font-extrabold tracking-tight text-slate-900">
                {restaurant.name}
              </h1>
              <p className="mt-1 flex items-center gap-1.5 text-sm text-slate-500">
                <MapPin className="h-4 w-4 text-slate-400" />
                {restaurant.address}
              </p>
              <div className="mt-2 flex flex-wrap items-center gap-2 text-xs">
                <span className="inline-flex items-center gap-1 rounded-full bg-emerald-50 px-2.5 py-0.5 font-semibold text-emerald-700">
                  <span className="h-1.5 w-1.5 rounded-full bg-emerald-500" /> Open Now
                </span>
                <span className="font-mono text-slate-400">
                  {restaurant.latitude.toFixed(4)}, {restaurant.longitude.toFixed(4)}
                </span>
              </div>
            </div>
          </div>

          {itemCount > 0 && cartRest?.id === restaurant.id && (
            <Link
              to="/cart"
              className="inline-flex items-center gap-2 rounded-2xl bg-tomato-500 px-5 py-3 text-sm font-bold text-white shadow-sm transition hover:bg-tomato-600"
            >
              <ShoppingBag className="h-4 w-4" />
              View Cart ({itemCount}) · {formatCurrency(subtotal)}
            </Link>
          )}
        </div>
      </div>

      <div className="grid gap-6 lg:grid-cols-3">
        {/* Menu */}
        <div className="space-y-4 lg:col-span-2">
          <div className="flex items-center gap-2">
            <UtensilsCrossed className="h-4 w-4 text-tomato-500" />
            <h2 className="text-lg font-extrabold text-slate-900">Popular Dishes</h2>
          </div>

          <div className="grid gap-3 sm:grid-cols-2">
            {SUGGESTED_MENU_ITEMS.map((item) => {
              const qty = getCartQty(item.item_name);
              return (
                <div
                  key={item.item_name}
                  className="flex flex-col justify-between rounded-2xl border border-slate-200 bg-white p-4 shadow-card transition hover:border-tomato-200"
                >
                  <div>
                    <div className="flex items-start justify-between gap-2">
                      <span className="rounded-md bg-slate-100 px-2 py-0.5 text-[10px] font-bold uppercase tracking-wider text-slate-500">
                        {item.category}
                      </span>
                      <span className="text-sm font-extrabold tabular-nums text-slate-900">
                        {formatCurrency(item.unit_price)}
                      </span>
                    </div>
                    <h3 className="mt-2 text-sm font-bold text-slate-900">{item.item_name}</h3>
                    <p className="mt-1 text-xs leading-relaxed text-slate-500">{item.desc}</p>
                  </div>

                  <div className="mt-4 flex justify-end">
                    {qty === 0 ? (
                      <button
                        type="button"
                        onClick={() => handleAdd(item.item_name, item.unit_price)}
                        className="inline-flex items-center gap-1 rounded-xl border border-tomato-200 bg-tomato-50 px-3.5 py-1.5 text-xs font-bold text-tomato-700 transition hover:bg-tomato-500 hover:text-white"
                      >
                        <Plus className="h-3.5 w-3.5" /> Add
                      </button>
                    ) : (
                      <div className="inline-flex items-center gap-2 rounded-xl bg-tomato-500 px-2 py-1 text-white shadow-sm">
                        <button
                          type="button"
                          onClick={() => updateQuantity(item.item_name, -1)}
                          className="rounded-lg p-1 hover:bg-white/20"
                        >
                          <Minus className="h-3 w-3" />
                        </button>
                        <span className="min-w-[18px] text-center text-xs font-bold tabular-nums">
                          {qty}
                        </span>
                        <button
                          type="button"
                          onClick={() => updateQuantity(item.item_name, 1)}
                          className="rounded-lg p-1 hover:bg-white/20"
                        >
                          <Plus className="h-3 w-3" />
                        </button>
                      </div>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        </div>

        {/* Custom item + mini cart */}
        <div className="space-y-4">
          <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-card">
            <h3 className="text-sm font-bold text-slate-900">Add Custom Item</h3>
            <p className="mt-0.5 text-xs text-slate-500">
              Backend validates quantities &amp; computes order total server-side.
            </p>
            <form onSubmit={handleAddCustom} className="mt-4 space-y-3">
              <div>
                <label className="mb-1 block text-xs font-semibold text-slate-700">Item Name</label>
                <input
                  type="text"
                  value={customName}
                  onChange={(e) => setCustomName(e.target.value)}
                  placeholder="e.g. Chicken Tikka Platter"
                  className="w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                  required
                />
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="mb-1 block text-xs font-semibold text-slate-700">Unit Price (₹)</label>
                  <input
                    type="number"
                    min="0.01"
                    step="0.01"
                    value={customPrice}
                    onChange={(e) => setCustomPrice(e.target.value)}
                    className="w-full rounded-xl border border-slate-200 px-3 py-2 text-sm tabular-nums focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                    required
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-semibold text-slate-700">Qty</label>
                  <input
                    type="number"
                    min={1}
                    max={100}
                    value={customQty}
                    onChange={(e) => setCustomQty(Number(e.target.value))}
                    className="w-full rounded-xl border border-slate-200 px-3 py-2 text-sm tabular-nums focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                    required
                  />
                </div>
              </div>
              <button
                type="submit"
                className="w-full rounded-xl bg-slate-900 py-2.5 text-sm font-bold text-white transition hover:bg-slate-800"
              >
                Add to Cart
              </button>
            </form>
          </div>

          {items.length > 0 && cartRest?.id === restaurant.id && (
            <div className="rounded-2xl border border-tomato-200 bg-tomato-50/40 p-5">
              <div className="flex items-center justify-between">
                <h3 className="text-sm font-bold text-slate-900">Your Cart</h3>
                <span className="text-xs font-bold text-tomato-600">{itemCount} items</span>
              </div>
              <div className="mt-3 space-y-2">
                {items.map((i) => (
                  <div key={i.item_name} className="flex items-center justify-between text-xs">
                    <span className="font-medium text-slate-700">
                      {i.quantity}× {i.item_name}
                    </span>
                    <span className="font-bold tabular-nums text-slate-900">
                      {formatCurrency(i.quantity * i.unit_price)}
                    </span>
                  </div>
                ))}
              </div>
              <div className="mt-3 flex items-center justify-between border-t border-tomato-200/70 pt-3 text-sm font-extrabold text-slate-900">
                <span>Subtotal</span>
                <span className="tabular-nums">{formatCurrency(subtotal)}</span>
              </div>
              <Link
                to="/cart"
                className="mt-4 flex w-full items-center justify-center gap-2 rounded-xl bg-tomato-500 py-2.5 text-sm font-bold text-white shadow-sm hover:bg-tomato-600"
              >
                Proceed to Checkout
              </Link>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
