import React from 'react';
import { BookingStatus } from '../api/types';

const STATUS_META: Record<BookingStatus, { label: string; classes: string }> = {
  PENDING: {
    label: 'Chờ thanh toán',
    classes: 'border-amber-500/40 bg-amber-500/15 text-amber-300',
  },
  CONFIRMED: {
    label: 'Đã xác nhận',
    classes: 'border-emerald-500/40 bg-emerald-500/15 text-emerald-300',
  },
  CHECKED_IN: {
    label: 'Đã check-in',
    classes: 'border-sky-500/40 bg-sky-500/15 text-sky-300',
  },
  CANCELLED: {
    label: 'Đã hủy',
    classes: 'border-rose-500/40 bg-rose-500/15 text-rose-300',
  },
  EXPIRED: {
    label: 'Hết hạn',
    classes: 'border-slate-500/40 bg-slate-500/15 text-slate-400',
  },
};

export const StatusBadge: React.FC<{ status: BookingStatus; className?: string }> = ({
  status,
  className = '',
}) => {
  const meta = STATUS_META[status] ?? {
    label: status,
    classes: 'border-slate-500/40 bg-slate-500/15 text-slate-300',
  };
  return (
    <span
      className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-semibold ${meta.classes} ${className}`}
    >
      {meta.label}
    </span>
  );
};
