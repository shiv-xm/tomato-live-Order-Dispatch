import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Bike, ChefHat, FlaskConical, ShieldAlert, ShoppingBag } from 'lucide-react';
import { DevSandboxModal } from '../components/DevSandboxModal';
import { MapView } from '../components/MapView';
import { useToast } from '../components/Toast';
import { useAuth } from '../context/AuthContext';
import type { UserRole } from '../types/api';

type RegisterRole = 'CUSTOMER' | 'RESTAURANT' | 'RIDER';

export function AuthPage() {
  const { login, register } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();

  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [role, setRole] = useState<RegisterRole>('CUSTOMER');
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [phone, setPhone] = useState('');
  const [restaurantName, setRestaurantName] = useState('');
  const [address, setAddress] = useState('');
  const [lat, setLat] = useState(19.076);
  const [lng, setLng] = useState(72.8777);
  const [capacity, setCapacity] = useState(2);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [sandboxOpen, setSandboxOpen] = useState(false);

  const redirectForRole = (r: UserRole) => {
    if (r === 'RESTAURANT') navigate('/restaurant');
    else if (r === 'RIDER') navigate('/rider');
    else if (r === 'ADMIN') navigate('/admin');
    else navigate('/');
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      if (mode === 'login') {
        const s = await login({ email: email.trim(), password });
        toast.success(`Welcome back, ${s.name}!`);
        redirectForRole(s.role);
      } else {
        const s = await register({
          name: name.trim(),
          email: email.trim(),
          password,
          role,
          phone: phone.trim() || undefined,
          ...(role === 'RESTAURANT'
            ? {
                restaurant_name: restaurantName.trim() || name.trim(),
                address: address.trim() || 'Mumbai, India',
                latitude: lat,
                longitude: lng,
              }
            : {}),
          ...(role === 'RIDER' ? { capacity } : {}),
        });
        toast.success(`Account created! Signed in as ${s.role}.`);
        redirectForRole(s.role);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Authentication failed');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="mx-auto max-w-5xl py-4">
      <div className="grid gap-6 lg:grid-cols-12">
        {/* Left brand panel */}
        <div className="flex flex-col justify-between rounded-3xl bg-gradient-to-br from-slate-900 via-slate-900 to-tomato-950 p-8 text-white shadow-float lg:col-span-5">
          <div>
            <div className="inline-flex h-12 w-12 items-center justify-center rounded-2xl bg-tomato-500 text-2xl font-extrabold shadow-lg">
              T
            </div>
            <h1 className="mt-6 text-3xl font-extrabold tracking-tight">
              Real-time delivery &amp; intelligent rider dispatch.
            </h1>
            <p className="mt-3 text-sm leading-relaxed text-slate-300">
              Experience the full Tomato platform: idempotent ordering, HMAC-SHA256 verified
              payments, async RabbitMQ dispatch, Redis GEO tracking, SSE live streaming, and
              grounded AI order support.
            </p>

            <div className="mt-8 space-y-3">
              {[
                { icon: ShoppingBag, title: 'Customer', desc: 'Browse, order, track live & chat with AI support' },
                { icon: ChefHat, title: 'Restaurant', desc: 'Accept paid orders & trigger async rider dispatch' },
                { icon: Bike, title: 'Rider', desc: 'Stream GPS pings & accept atomic dispatch offers' },
              ].map((item) => (
                <div
                  key={item.title}
                  className="flex items-start gap-3 rounded-2xl bg-white/5 p-3.5 ring-1 ring-white/10"
                >
                  <item.icon className="mt-0.5 h-5 w-5 shrink-0 text-tomato-400" />
                  <div>
                    <div className="text-sm font-bold">{item.title}</div>
                    <div className="text-xs text-slate-300">{item.desc}</div>
                  </div>
                </div>
              ))}
            </div>
          </div>

          <button
            type="button"
            onClick={() => setSandboxOpen(true)}
            className="mt-8 flex w-full items-center justify-center gap-2 rounded-2xl bg-white/10 px-4 py-3 text-sm font-bold text-white ring-1 ring-white/20 transition hover:bg-white/20"
          >
            <FlaskConical className="h-4 w-4 text-amber-300" />
            Launch Quick Demo Sandbox (3 Roles)
          </button>
        </div>

        {/* Right form card */}
        <div className="rounded-3xl border border-slate-200 bg-white p-6 shadow-soft sm:p-8 lg:col-span-7">
          <div className="flex rounded-2xl bg-slate-100 p-1">
            <button
              type="button"
              onClick={() => {
                setMode('login');
                setError(null);
              }}
              className={`flex-1 rounded-xl py-2.5 text-sm font-bold transition ${
                mode === 'login' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-500 hover:text-slate-800'
              }`}
            >
              Sign In
            </button>
            <button
              type="button"
              onClick={() => {
                setMode('register');
                setError(null);
              }}
              className={`flex-1 rounded-xl py-2.5 text-sm font-bold transition ${
                mode === 'register' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-500 hover:text-slate-800'
              }`}
            >
              Create Account
            </button>
          </div>

          <form onSubmit={handleSubmit} className="mt-6 space-y-4">
            {mode === 'register' && (
              <>
                <div>
                  <label className="mb-1.5 block text-xs font-bold uppercase tracking-wider text-slate-500">
                    Choose Role
                  </label>
                  <div className="grid grid-cols-3 gap-2">
                    {(
                      [
                        { key: 'CUSTOMER', label: 'Customer', icon: ShoppingBag },
                        { key: 'RESTAURANT', label: 'Restaurant', icon: ChefHat },
                        { key: 'RIDER', label: 'Rider', icon: Bike },
                      ] as const
                    ).map((opt) => (
                      <button
                        key={opt.key}
                        type="button"
                        onClick={() => setRole(opt.key)}
                        className={`flex flex-col items-center gap-1.5 rounded-2xl border p-3 text-xs font-bold transition ${
                          role === opt.key
                            ? 'border-tomato-500 bg-tomato-50 text-tomato-700'
                            : 'border-slate-200 text-slate-600 hover:bg-slate-50'
                        }`}
                      >
                        <opt.icon className="h-4 w-4" />
                        {opt.label}
                      </button>
                    ))}
                  </div>
                </div>

                <div className="grid gap-4 sm:grid-cols-2">
                  <div>
                    <label className="mb-1 block text-xs font-semibold text-slate-700">Full Name</label>
                    <input
                      type="text"
                      value={name}
                      onChange={(e) => setName(e.target.value)}
                      placeholder="Alice Sharma"
                      className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                      required
                    />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs font-semibold text-slate-700">Phone (optional)</label>
                    <input
                      type="text"
                      value={phone}
                      onChange={(e) => setPhone(e.target.value)}
                      placeholder="+91 98765 43210"
                      className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                    />
                  </div>
                </div>
              </>
            )}

            <div className="grid gap-4 sm:grid-cols-2">
              <div className={mode === 'login' ? 'sm:col-span-2' : ''}>
                <label className="mb-1 block text-xs font-semibold text-slate-700">Email Address</label>
                <input
                  type="email"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="you@example.com"
                  className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                  required
                />
              </div>
              <div className={mode === 'login' ? 'sm:col-span-2' : ''}>
                <label className="mb-1 block text-xs font-semibold text-slate-700">Password</label>
                <input
                  type="password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder={mode === 'register' ? 'Minimum 8 characters' : '••••••••'}
                  minLength={mode === 'register' ? 8 : 1}
                  className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                  required
                />
              </div>
            </div>

            {mode === 'register' && role === 'RESTAURANT' && (
              <div className="space-y-3 rounded-2xl border border-amber-200 bg-amber-50/50 p-4">
                <div className="grid gap-3 sm:grid-cols-2">
                  <div>
                    <label className="mb-1 block text-xs font-semibold text-slate-700">Restaurant Name</label>
                    <input
                      type="text"
                      value={restaurantName}
                      onChange={(e) => setRestaurantName(e.target.value)}
                      placeholder="Spice Route Kitchen"
                      className="w-full rounded-xl border border-slate-200 bg-white px-3 py-2 text-sm focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                      required
                    />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs font-semibold text-slate-700">Street Address</label>
                    <input
                      type="text"
                      value={address}
                      onChange={(e) => setAddress(e.target.value)}
                      placeholder="Bandra West, Mumbai"
                      className="w-full rounded-xl border border-slate-200 bg-white px-3 py-2 text-sm focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                      required
                    />
                  </div>
                </div>
                <MapView
                  center={[lat, lng]}
                  zoom={12}
                  heightClass="h-44"
                  fitBounds={false}
                  markers={[{ id: 'rest-pin', lat, lng, kind: 'restaurant', label: restaurantName || 'Restaurant location' }]}
                  onPickLocation={(newLat, newLng) => {
                    setLat(newLat);
                    setLng(newLng);
                  }}
                />
                <div className="flex items-center justify-between text-[11px] font-mono text-slate-500">
                  <span>Lat: {lat.toFixed(5)}</span>
                  <span>Lng: {lng.toFixed(5)}</span>
                </div>
              </div>
            )}

            {mode === 'register' && role === 'RIDER' && (
              <div className="rounded-2xl border border-emerald-200 bg-emerald-50/50 p-4">
                <div className="flex items-center justify-between">
                  <label className="text-xs font-semibold text-slate-700">
                    Concurrent Delivery Capacity
                  </label>
                  <span className="rounded-full bg-white px-2.5 py-0.5 text-xs font-bold text-emerald-700 ring-1 ring-emerald-200">
                    {capacity} {capacity === 1 ? 'order' : 'orders'}
                  </span>
                </div>
                <input
                  type="range"
                  min={1}
                  max={10}
                  value={capacity}
                  onChange={(e) => setCapacity(Number(e.target.value))}
                  className="mt-2 w-full accent-emerald-600"
                />
                <p className="mt-1 text-[11px] text-slate-500">
                  Enforced atomically in PostgreSQL via CHECK constraint &amp; locked updates.
                </p>
              </div>
            )}

            {error && (
              <div className="rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs font-medium text-rose-700">
                {error}
              </div>
            )}

            <button
              type="submit"
              disabled={loading}
              className="w-full rounded-xl bg-tomato-500 py-3 text-sm font-bold text-white shadow-sm transition hover:bg-tomato-600 disabled:opacity-60"
            >
              {loading
                ? 'Please wait…'
                : mode === 'login'
                  ? 'Sign In'
                  : `Register as ${role}`}
            </button>
          </form>

          {mode === 'login' && (
            <div className="mt-5 flex items-start gap-2 rounded-xl border border-slate-200 bg-slate-50 p-3 text-xs text-slate-500">
              <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-slate-400" />
              <span>
                Admin accounts cannot self-register for security. Sign in with an existing admin
                account to access the Ops Dashboard.
              </span>
            </div>
          )}
        </div>
      </div>

      {sandboxOpen && <DevSandboxModal onClose={() => setSandboxOpen(false)} />}
    </div>
  );
}
