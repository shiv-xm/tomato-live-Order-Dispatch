import type { OrderStatus } from '../types/api';

export function formatCurrency(amount: number | string | null | undefined): string {
  const num = Number(amount ?? 0);
  if (Number.isNaN(num)) return '₹0.00';
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(num);
}

export function formatShortId(id: string | null | undefined): string {
  if (!id) return '—';
  return id.slice(0, 8);
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '—';
  return d.toLocaleString(undefined, {
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  });
}

export function formatTimeAgo(iso: string | null | undefined): string {
  if (!iso) return '—';
  const diffSec = Math.max(0, Math.floor((Date.now() - new Date(iso).getTime()) / 1000));
  if (diffSec < 10) return 'just now';
  if (diffSec < 60) return `${diffSec}s ago`;
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin}m ago`;
  const diffHr = Math.floor(diffMin / 60);
  if (diffHr < 24) return `${diffHr}h ago`;
  return `${Math.floor(diffHr / 24)}d ago`;
}

export function haversineKm(lat1: number, lng1: number, lat2: number, lng2: number): number {
  const R = 6371;
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) ** 2;
  return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

export const ORDER_STATUS_META: Record<
  OrderStatus,
  { label: string; bg: string; text: string; dot: string; border: string; step: number }
> = {
  PLACED: {
    label: 'Placed',
    bg: 'bg-sky-50',
    text: 'text-sky-700',
    dot: 'bg-sky-500',
    border: 'border-sky-200',
    step: 0,
  },
  ACCEPTED: {
    label: 'Accepted',
    bg: 'bg-indigo-50',
    text: 'text-indigo-700',
    dot: 'bg-indigo-500',
    border: 'border-indigo-200',
    step: 1,
  },
  READY: {
    label: 'Ready for Pickup',
    bg: 'bg-amber-50',
    text: 'text-amber-700',
    dot: 'bg-amber-500',
    border: 'border-amber-200',
    step: 2,
  },
  PICKED_UP: {
    label: 'Out for Delivery',
    bg: 'bg-orange-50',
    text: 'text-orange-700',
    dot: 'bg-orange-500',
    border: 'border-orange-200',
    step: 3,
  },
  DELIVERED: {
    label: 'Delivered',
    bg: 'bg-emerald-50',
    text: 'text-emerald-700',
    dot: 'bg-emerald-500',
    border: 'border-emerald-200',
    step: 4,
  },
  CANCELLED: {
    label: 'Cancelled',
    bg: 'bg-rose-50',
    text: 'text-rose-700',
    dot: 'bg-rose-500',
    border: 'border-rose-200',
    step: -1,
  },
};

export function createUuid(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === 'x' ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

// Curated starter menu items for ordering from any active restaurant
// (The Tomato backend accepts arbitrary item_name, quantity, unit_price on POST /api/orders)
export const SUGGESTED_MENU_ITEMS = [
  { item_name: 'Hyderabadi Dum Biryani', category: 'Mains', unit_price: 299, desc: 'Aromatic basmati rice layered with saffron & spices' },
  { item_name: 'Butter Chicken Masala', category: 'Mains', unit_price: 349, desc: 'Velvety tomato-cashew gravy with smoky tandoori chicken' },
  { item_name: 'Paneer Tikka Roll', category: 'Wraps', unit_price: 189, desc: 'Char-grilled cottage cheese wrapped in flaky paratha' },
  { item_name: 'Margherita Woodfire Pizza', category: 'Pizza', unit_price: 399, desc: 'San Marzano tomato sauce, fior di latte, fresh basil' },
  { item_name: 'Crispy Garlic Naan (2 pcs)', category: 'Sides', unit_price: 95, desc: 'Tandoor-baked flatbread brushed with herb butter' },
  { item_name: 'Masala Chai Flask', category: 'Drinks', unit_price: 120, desc: 'Freshly crushed cardamom & ginger brewed tea' },
  { item_name: 'Mango Lassi', category: 'Drinks', unit_price: 140, desc: 'Chilled Alphonso mango blended with creamy yogurt' },
  { item_name: 'Gulab Jamun (2 pcs)', category: 'Dessert', unit_price: 110, desc: 'Warm milk dumplings soaked in rose-cardamom syrup' },
];
