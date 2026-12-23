import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  ChevronRight,
  LocateFixed,
  MapPin,
  RefreshCw,
  Search,
  SlidersHorizontal,
  Store,
} from 'lucide-react';
import { MapView } from '../components/MapView';
import { api } from '../lib/api';
import { haversineKm } from '../lib/format';
import type { RestaurantResponse } from '../types/api';

export function RestaurantsPage() {
  const [restaurants, setRestaurants] = useState<RestaurantResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [search, setSearch] = useState('');
  const [showMap, setShowMap] = useState(true);

  const [useProximity, setUseProximity] = useState(false);
  const [lat, setLat] = useState(19.076);
  const [lng, setLng] = useState(72.8777);
  const [radiusKm, setRadiusKm] = useState(10);

  const fetchRestaurants = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const list = useProximity
        ? await api.listRestaurants({ lat, lng, radiusKm })
        : await api.listRestaurants();
      setRestaurants(list);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load restaurants');
    } finally {
      setLoading(false);
    }
  }, [useProximity, lat, lng, radiusKm]);

  useEffect(() => {
    fetchRestaurants();
  }, [fetchRestaurants]);

  const handleUseMyLocation = () => {
    if (!navigator.geolocation) return;
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        setLat(Number(pos.coords.latitude.toFixed(6)));
        setLng(Number(pos.coords.longitude.toFixed(6)));
        setUseProximity(true);
      },
      () => {
        setUseProximity(true);
      }
    );
  };

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return restaurants;
    return restaurants.filter(
      (r) => r.name.toLowerCase().includes(q) || r.address.toLowerCase().includes(q)
    );
  }, [restaurants, search]);

  const mapMarkers = useMemo(
    () => [
      ...(useProximity
        ? [{ id: 'me', lat, lng, kind: 'customer' as const, label: 'Search Center' }]
        : []),
      ...filtered.map((r) => ({
        id: r.id,
        lat: r.latitude,
        lng: r.longitude,
        kind: 'restaurant' as const,
        label: r.name,
        sublabel: r.address,
      })),
    ],
    [filtered, useProximity, lat, lng]
  );

  return (
    <div className="space-y-6">
      {/* Hero Banner */}
      <div className="relative overflow-hidden rounded-3xl bg-gradient-to-r from-tomato-600 via-tomato-500 to-orange-500 p-6 text-white shadow-soft sm:p-8">
        <div className="relative z-10 max-w-2xl">
          <span className="inline-flex items-center gap-1.5 rounded-full bg-white/15 px-3 py-1 text-xs font-bold uppercase tracking-wider backdrop-blur">
            PostGIS Geo-Discovery
          </span>
          <h1 className="mt-3 text-2xl font-extrabold tracking-tight sm:text-4xl">
            Fresh food, dispatched in real time.
          </h1>
          <p className="mt-2 text-sm text-white/90 sm:text-base">
            Explore active kitchens near you, build your order, and watch your rider arrive live on
            the map via Server-Sent Events.
          </p>

          <div className="mt-5 flex flex-col gap-2.5 sm:flex-row">
            <div className="relative flex-1">
              <Search className="absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
              <input
                type="text"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                placeholder="Search restaurants or neighborhoods…"
                className="w-full rounded-2xl bg-white py-3 pl-10 pr-4 text-sm font-medium text-slate-900 placeholder:text-slate-400 focus:outline-none focus:ring-4 focus:ring-white/30"
              />
            </div>
            <button
              type="button"
              onClick={handleUseMyLocation}
              className="inline-flex items-center justify-center gap-2 rounded-2xl bg-slate-900 px-5 py-3 text-sm font-bold text-white transition hover:bg-slate-800"
            >
              <LocateFixed className="h-4 w-4" />
              Near Me
            </button>
          </div>
        </div>
        <div className="pointer-events-none absolute -right-12 -top-12 h-64 w-64 rounded-full bg-white/10 blur-2xl" />
        <div className="pointer-events-none absolute -bottom-16 right-20 h-48 w-48 rounded-full bg-amber-300/20 blur-2xl" />
      </div>

      {/* Filter Bar */}
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-slate-200 bg-white px-4 py-3 shadow-card">
        <div className="flex flex-wrap items-center gap-3">
          <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-bold text-slate-700">
            <input
              type="checkbox"
              checked={useProximity}
              onChange={(e) => setUseProximity(e.target.checked)}
              className="h-4 w-4 rounded accent-tomato-500"
            />
            <SlidersHorizontal className="h-3.5 w-3.5 text-slate-400" />
            PostGIS Radius Filter
          </label>
          {useProximity && (
            <div className="flex flex-wrap items-center gap-2 text-xs">
              <input
                type="number"
                step="0.001"
                value={lat}
                onChange={(e) => setLat(Number(e.target.value))}
                className="w-24 rounded-lg border border-slate-200 px-2 py-1 font-mono"
                aria-label="Latitude"
              />
              <input
                type="number"
                step="0.001"
                value={lng}
                onChange={(e) => setLng(Number(e.target.value))}
                className="w-24 rounded-lg border border-slate-200 px-2 py-1 font-mono"
                aria-label="Longitude"
              />
              <select
                value={radiusKm}
                onChange={(e) => setRadiusKm(Number(e.target.value))}
                className="rounded-lg border border-slate-200 px-2 py-1 font-semibold"
              >
                <option value={2}>2 km</option>
                <option value={5}>5 km</option>
                <option value={10}>10 km</option>
                <option value={25}>25 km</option>
              </select>
            </div>
          )}
        </div>

        <div className="flex items-center gap-2">
          <span className="text-xs font-semibold text-slate-500">
            {filtered.length} {filtered.length === 1 ? 'restaurant' : 'restaurants'}
          </span>
          <button
            type="button"
            onClick={() => setShowMap((v) => !v)}
            className="rounded-xl border border-slate-200 px-3 py-1.5 text-xs font-bold text-slate-700 hover:bg-slate-50"
          >
            {showMap ? 'Hide Map' : 'Show Map'}
          </button>
          <button
            type="button"
            onClick={fetchRestaurants}
            className="rounded-xl border border-slate-200 p-1.5 text-slate-500 hover:bg-slate-50 hover:text-slate-800"
            title="Refresh restaurants"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} />
          </button>
        </div>
      </div>

      {/* Interactive Map */}
      {showMap && (
        <MapView
          center={[lat, lng]}
          zoom={12}
          heightClass="h-72"
          markers={mapMarkers}
          onPickLocation={
            useProximity
              ? (newLat, newLng) => {
                  setLat(newLat);
                  setLng(newLng);
                }
              : undefined
          }
        />
      )}

      {/* Error */}
      {error && (
        <div className="rounded-2xl border border-rose-200 bg-rose-50 p-4 text-sm font-medium text-rose-700">
          {error}
        </div>
      )}

      {/* Grid */}
      {loading ? (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {[1, 2, 3, 4, 5, 6].map((i) => (
            <div
              key={i}
              className="h-44 animate-pulse rounded-2xl border border-slate-200 bg-white p-5"
            />
          ))}
        </div>
      ) : filtered.length === 0 ? (
        <div className="rounded-3xl border border-dashed border-slate-300 bg-white p-12 text-center">
          <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-2xl bg-slate-100 text-slate-400">
            <Store className="h-6 w-6" />
          </div>
          <h3 className="mt-4 text-base font-bold text-slate-900">No active restaurants found</h3>
          <p className="mx-auto mt-1 max-w-md text-sm text-slate-500">
            Register a Restaurant account or click <span className="font-semibold">Quick Demo Sandbox</span> in
            the sidebar to seed a Restaurant, Customer, and Rider instantly.
          </p>
        </div>
      ) : (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {filtered.map((r, idx) => {
            const distKm = useProximity ? haversineKm(lat, lng, r.latitude, r.longitude) : null;
            const palettes = [
              'from-amber-400 to-orange-500',
              'from-rose-400 to-tomato-600',
              'from-emerald-400 to-teal-600',
              'from-indigo-400 to-violet-600',
            ];
            return (
              <Link
                key={r.id}
                to={`/restaurants/${r.id}`}
                className="group overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-card transition hover:-translate-y-0.5 hover:border-tomato-200 hover:shadow-soft"
              >
                <div
                  className={`relative flex h-28 items-end bg-gradient-to-br ${palettes[idx % palettes.length]} p-4`}
                >
                  <div className="flex h-11 w-11 items-center justify-center rounded-2xl bg-white/95 text-lg font-extrabold text-slate-900 shadow-sm">
                    {r.name.slice(0, 1).toUpperCase()}
                  </div>
                  {distKm !== null && (
                    <span className="ml-auto rounded-full bg-slate-900/75 px-2.5 py-1 text-[11px] font-bold text-white backdrop-blur">
                      {distKm.toFixed(1)} km away
                    </span>
                  )}
                </div>
                <div className="p-4">
                  <div className="flex items-start justify-between gap-2">
                    <h3 className="text-base font-bold text-slate-900 group-hover:text-tomato-600">
                      {r.name}
                    </h3>
                    <ChevronRight className="mt-0.5 h-4 w-4 shrink-0 text-slate-300 transition group-hover:translate-x-0.5 group-hover:text-tomato-500" />
                  </div>
                  <p className="mt-1 flex items-center gap-1.5 text-xs text-slate-500">
                    <MapPin className="h-3.5 w-3.5 shrink-0 text-slate-400" />
                    <span className="truncate">{r.address}</span>
                  </p>
                  <div className="mt-3 flex items-center justify-between border-t border-slate-100 pt-3 text-[11px]">
                    <span className="inline-flex items-center gap-1 font-semibold text-emerald-600">
                      <span className="h-1.5 w-1.5 rounded-full bg-emerald-500" />
                      Accepting Orders
                    </span>
                    <span className="font-mono text-slate-400">
                      {r.latitude.toFixed(3)}, {r.longitude.toFixed(3)}
                    </span>
                  </div>
                </div>
              </Link>
            );
          })}
        </div>
      )}
    </div>
  );
}
