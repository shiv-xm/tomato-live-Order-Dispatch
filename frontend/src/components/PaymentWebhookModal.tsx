import React, { useState } from 'react';
import { CreditCard, Lock, ShieldCheck, X } from 'lucide-react';
import { api } from '../lib/api';
import { createUuid, formatCurrency, formatShortId } from '../lib/format';
import type { OrderResponse } from '../types/api';
import { useToast } from './Toast';

interface PaymentWebhookModalProps {
  order: OrderResponse;
  onClose: () => void;
  onSuccess: () => void;
}

const SECRET_STORAGE_KEY = 'tomato_dev_webhook_secret';

export function PaymentWebhookModal({ order, onClose, onSuccess }: PaymentWebhookModalProps) {
  const toast = useToast();
  const [secret, setSecret] = useState(
    () => sessionStorage.getItem(SECRET_STORAGE_KEY) ?? ''
  );
  const [eventId, setEventId] = useState(() => `evt_${createUuid().slice(0, 12)}`);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!secret.trim()) {
      setError('Enter your backend PAYMENT_WEBHOOK_SECRET from .env to sign the webhook.');
      return;
    }
    setLoading(true);
    setError(null);
    try {
      sessionStorage.setItem(SECRET_STORAGE_KEY, secret.trim());
      await api.sendSignedPaymentWebhook(
        secret.trim(),
        eventId.trim() || `evt_${createUuid().slice(0, 12)}`,
        order.id,
        Number(order.total)
      );
      toast.success(`Payment webhook verified for order ${formatShortId(order.id)}.`);
      onSuccess();
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Webhook failed');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4 backdrop-blur-sm">
      <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-6 shadow-float">
        <div className="flex items-start justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-emerald-50 text-emerald-600">
              <CreditCard className="h-5 w-5" />
            </div>
            <div>
              <h3 className="text-base font-bold text-slate-900">Simulate Payment Webhook</h3>
              <p className="text-xs text-slate-500">
                Signs raw payload with HMAC-SHA256 in your browser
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

        <div className="mt-4 rounded-xl border border-slate-100 bg-slate-50 p-3 text-xs text-slate-600">
          <div className="flex items-center justify-between py-0.5">
            <span>Order ID</span>
            <span className="font-mono font-semibold text-slate-800">{formatShortId(order.id)}</span>
          </div>
          <div className="flex items-center justify-between py-0.5">
            <span>Verified Amount</span>
            <span className="font-semibold tabular-nums text-slate-900">
              {formatCurrency(order.total)}
            </span>
          </div>
        </div>

        <form onSubmit={handleSubmit} className="mt-4 space-y-3.5">
          <div>
            <label className="mb-1 flex items-center gap-1.5 text-xs font-semibold text-slate-700">
              <Lock className="h-3.5 w-3.5 text-slate-400" />
              PAYMENT_WEBHOOK_SECRET
            </label>
            <input
              type="password"
              value={secret}
              onChange={(e) => setSecret(e.target.value)}
              placeholder="Paste secret from your .env file"
              className="w-full rounded-xl border border-slate-200 px-3 py-2 text-sm font-mono focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
              required
            />
            <p className="mt-1 text-[11px] text-slate-400">
              Stored only in tab session storage. Sent as <code className="font-mono">X-Signature: t=...,v1=...</code>
            </p>
          </div>

          <div>
            <label className="mb-1 block text-xs font-semibold text-slate-700">
              Provider Event ID (idempotency test)
            </label>
            <input
              type="text"
              value={eventId}
              onChange={(e) => setEventId(e.target.value)}
              className="w-full rounded-xl border border-slate-200 px-3 py-2 text-sm font-mono focus:border-tomato-400 focus:outline-none focus:ring-2 focus:ring-tomato-100"
              required
            />
          </div>

          {error && (
            <div className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs font-medium text-rose-700">
              {error}
            </div>
          )}

          <div className="flex items-center justify-end gap-2 pt-2">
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
              className="inline-flex items-center gap-1.5 rounded-xl bg-emerald-600 px-4 py-2 text-sm font-semibold text-white shadow-sm hover:bg-emerald-700 disabled:opacity-60"
            >
              <ShieldCheck className="h-4 w-4" />
              {loading ? 'Signing & Sending…' : 'Send Signed Webhook'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
