import { ORDER_STATUS_META } from '../lib/format';
import type { OrderStatus, UserRole } from '../types/api';

export function OrderStatusBadge({ status }: { status: OrderStatus }) {
  const meta = ORDER_STATUS_META[status] ?? ORDER_STATUS_META.PLACED;
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-semibold ${meta.bg} ${meta.text} ${meta.border}`}
    >
      <span className={`h-1.5 w-1.5 rounded-full ${meta.dot}`} />
      {meta.label}
    </span>
  );
}

const ROLE_STYLES: Record<UserRole, string> = {
  CUSTOMER: 'bg-sky-50 text-sky-700 border-sky-200',
  RESTAURANT: 'bg-amber-50 text-amber-700 border-amber-200',
  RIDER: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  ADMIN: 'bg-violet-50 text-violet-700 border-violet-200',
};

export function RoleBadge({ role }: { role: UserRole }) {
  return (
    <span
      className={`inline-flex items-center rounded-md border px-2 py-0.5 text-[11px] font-bold uppercase tracking-wide ${ROLE_STYLES[role]}`}
    >
      {role}
    </span>
  );
}

export function PaymentBadge({ paid }: { paid: boolean }) {
  return paid ? (
    <span className="inline-flex items-center gap-1 rounded-full border border-emerald-200 bg-emerald-50 px-2 py-0.5 text-[11px] font-semibold text-emerald-700">
      <span className="h-1.5 w-1.5 rounded-full bg-emerald-500" />
      Paid
    </span>
  ) : (
    <span className="inline-flex items-center gap-1 rounded-full border border-amber-200 bg-amber-50 px-2 py-0.5 text-[11px] font-semibold text-amber-700">
      <span className="h-1.5 w-1.5 rounded-full bg-amber-500" />
      Payment Pending
    </span>
  );
}
