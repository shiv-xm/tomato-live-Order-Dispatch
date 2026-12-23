import React, { useState } from 'react';
import { FlaskConical, Rocket, X } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { api } from '../lib/api';
import { useToast } from './Toast';

interface DevSandboxModalProps {
  onClose: () => void;
}

export function DevSandboxModal({ onClose }: DevSandboxModalProps) {
  const { addSavedSession } = useAuth();
  const toast = useToast();
  const [lat, setLat] = useState('19.0760');
  const [lng, setLng] = useState('72.8777');
  const [riderCapacity, setRiderCapacity] = useState('2');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleProvision = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      const res = await api.createEvalActors({
        riders: 1,
        restaurants: 1,
        customers: 1,
        near: { lat: Number(lat), lng: Number(lng) },
        rider_capacity: Number(riderCapacity) || 2,
      });

      const rest = res.restaurants[0];
      const rider = res.riders[0];
      const cust = res.customers[0];

      if (rest) {
        addSavedSession({
          token: rest.token,
          userId: `rest-${rest.id}`,
          actorId: rest.id,
          name: 'Sandbox Restaurant',
          email: `eval-rest-${rest.id.slice(0, 6)}@tomato.local`,
          role: 'RESTAURANT',
          label: 'Sandbox',
        });
      }
      if (rider) {
        addSavedSession({
          token: rider.token,
          userId: `rider-${rider.id}`,
          actorId: rider.id,
          name: 'Sandbox Rider',
          email: `eval-rider-${rider.id.slice(0, 6)}@tomato.local`,
          role: 'RIDER',
          label: 'Sandbox',
        });
      }
      if (cust) {
        addSavedSession(
          {
            token: cust.token,
            userId: `cust-${cust.id}`,
            actorId: cust.id,
            name: 'Sandbox Customer',
            email: `eval-cust-${cust.id.slice(0, 6)}@tomato.local`,
            role: 'CUSTOMER',
            label: 'Sandbox',
          },
          true
        );
      }

      toast.success('Provisioned Customer, Restaurant & Rider! Switch roles in the sidebar.');
      onClose();
    } catch (err) {
      setError(
        err instanceof Error
          ? `${err.message}. Ensure backend is running with EVAL_ENABLED=true.`
          : 'Failed to provision sandbox actors.'
      );
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4 backdrop-blur-sm">
      <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-6 shadow-float">
        <div className="flex items-start justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-violet-50 text-violet-600">
              <FlaskConical className="h-5 w-5" />
            </div>
            <div>
              <h3 className="text-base font-bold text-slate-900">Quick Demo Sandbox</h3>
              <p className="text-xs text-slate-500">
                Calls <code className="font-mono">POST /api/eval/actors</code> (dev mode)
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-100 hover:text-slate-700"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <p className="mt-3 text-xs leading-relaxed text-slate-600">
          Provisions a real PostgreSQL Customer, Restaurant, and online Redis GEO Rider near the
          chosen coordinates so you can test the entire order → payment → dispatch → SSE tracking
          loop by switching sessions.
        </p>

        <form onSubmit={handleProvision} className="mt-4 space-y-3">
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs font-semibold text-slate-700">Latitude</label>
              <input
                type="number"
                step="any"
                value={lat}
                onChange={(e) => setLat(e.target.value)}
                className="w-full rounded-xl border border-slate-200 px-3 py-2 text-sm font-mono focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                required
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold text-slate-700">Longitude</label>
              <input
                type="number"
                step="any"
                value={lng}
                onChange={(e) => setLng(e.target.value)}
                className="w-full rounded-xl border border-slate-200 px-3 py-2 text-sm font-mono focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
                required
              />
            </div>
          </div>

          <div>
            <label className="mb-1 block text-xs font-semibold text-slate-700">Rider Capacity</label>
            <input
              type="number"
              min={1}
              max={10}
              value={riderCapacity}
              onChange={(e) => setRiderCapacity(e.target.value)}
              className="w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
              required
            />
          </div>

          {error && (
            <div className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs font-medium text-rose-700">
              {error}
            </div>
          )}

          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={onClose}
              className="rounded-xl border border-slate-200 px-4 py-2 text-sm font-semibold text-slate-600 hover:bg-slate-50"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={loading}
              className="inline-flex items-center gap-1.5 rounded-xl bg-tomato-500 px-4 py-2 text-sm font-semibold text-white shadow-sm hover:bg-tomato-600 disabled:opacity-60"
            >
              <Rocket className="h-4 w-4" />
              {loading ? 'Provisioning…' : 'Create & Launch Trio'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
