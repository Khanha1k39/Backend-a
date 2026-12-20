import React, { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { QRCodeSVG } from 'qrcode.react';
import { ArrowRight, Clock, MapPin, QrCode, Ticket, X } from 'lucide-react';
import { fetchMyBookings } from '../api/endpoints';
import { BookingDto, BookingStatus } from '../api/types';
import { Spinner } from '../components/Spinner';
import { StatusBadge } from '../components/StatusBadge';
import { formatDateTime, formatVnd } from '../utils/format';

type FilterTab = 'ALL' | 'CONFIRMED' | 'PENDING' | 'OTHER';

export const MyTicketsPage: React.FC = () => {
  const [filter, setFilter] = useState<FilterTab>('ALL');
  const [qrModalBooking, setQrModalBooking] = useState<BookingDto | null>(null);

  const bookingsQuery = useQuery({
    queryKey: ['my-bookings'],
    queryFn: fetchMyBookings,
  });

  const sortedBookings = useMemo(() => {
    const list = [...(bookingsQuery.data ?? [])].sort(
      (a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime()
    );
    if (filter === 'ALL') return list;
    if (filter === 'CONFIRMED') {
      return list.filter((b) => b.status === 'CONFIRMED' || b.status === 'CHECKED_IN');
    }
    if (filter === 'PENDING') {
      return list.filter((b) => b.status === 'PENDING');
    }
    return list.filter((b) => b.status === 'CANCELLED' || b.status === 'EXPIRED');
  }, [bookingsQuery.data, filter]);

  const counts = useMemo(() => {
    const all = bookingsQuery.data ?? [];
    const byStatus = (s: BookingStatus[]) => all.filter((b) => s.includes(b.status)).length;
    return {
      ALL: all.length,
      CONFIRMED: byStatus(['CONFIRMED', 'CHECKED_IN']),
      PENDING: byStatus(['PENDING']),
      OTHER: byStatus(['CANCELLED', 'EXPIRED']),
    };
  }, [bookingsQuery.data]);

  return (
    <div className="mx-auto max-w-5xl px-4 py-8 sm:px-6 lg:px-8">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-extrabold text-white sm:text-3xl">Vé của tôi</h1>
          <p className="mt-1 text-sm text-slate-400">
            Quản lý lịch sử đặt vé và xuất trình mã QR tại rạp
          </p>
        </div>

        <div className="inline-flex flex-wrap gap-1.5 rounded-2xl border border-cinema-border bg-cinema-surface p-1">
          {(
            [
              ['ALL', 'Tất cả'],
              ['CONFIRMED', 'Vé hợp lệ'],
              ['PENDING', 'Chờ thanh toán'],
              ['OTHER', 'Đã hủy / Hết hạn'],
            ] as [FilterTab, string][]
          ).map(([key, label]) => (
            <button
              key={key}
              type="button"
              onClick={() => setFilter(key)}
              className={`rounded-xl px-3.5 py-1.5 text-xs font-semibold transition ${
                filter === key
                  ? 'bg-cinema-accent text-white'
                  : 'text-slate-400 hover:text-white'
              }`}
            >
              {label} ({counts[key]})
            </button>
          ))}
        </div>
      </div>

      {bookingsQuery.isLoading ? (
        <div className="flex min-h-[320px] flex-col items-center justify-center gap-3">
          <Spinner size="lg" />
          <p className="text-sm text-slate-400">Đang tải danh sách vé...</p>
        </div>
      ) : sortedBookings.length === 0 ? (
        <div className="mt-8 flex min-h-[280px] flex-col items-center justify-center rounded-3xl border border-dashed border-cinema-border bg-cinema-surface/50 p-10 text-center">
          <Ticket className="h-12 w-12 text-slate-600" />
          <p className="mt-4 text-base font-semibold text-slate-200">Bạn chưa có vé nào</p>
          <p className="mt-1 text-sm text-slate-400">
            Khám phá các bộ phim đang chiếu và đặt vé ngay hôm nay!
          </p>
          <Link
            to="/"
            className="mt-5 inline-flex items-center gap-2 rounded-xl bg-cinema-accent px-5 py-2.5 text-sm font-semibold text-white transition hover:bg-cinema-accentHover"
          >
            Xem phim đang chiếu
          </Link>
        </div>
      ) : (
        <div className="mt-6 space-y-4">
          {sortedBookings.map((booking) => {
            const hasQr =
              (booking.status === 'CONFIRMED' || booking.status === 'CHECKED_IN') &&
              Boolean(booking.ticketCode);

            return (
              <article
                key={booking.id}
                className="overflow-hidden rounded-3xl border border-cinema-border bg-cinema-surface shadow-card transition hover:border-slate-600"
              >
                <div className="flex flex-col md:flex-row">
                  {/* Left: Ticket Info */}
                  <div className="flex-1 p-5 sm:p-6">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <StatusBadge status={booking.status} />
                      <span className="font-mono text-[11px] text-slate-500">
                        Đặt lúc {formatDateTime(booking.createdAt)}
                      </span>
                    </div>

                    <h2 className="mt-3 text-xl font-bold text-white">{booking.movieTitle}</h2>

                    <div className="mt-3 grid grid-cols-1 gap-2 text-sm text-slate-300 sm:grid-cols-2">
                      <p className="flex items-center gap-2">
                        <MapPin className="h-4 w-4 shrink-0 text-cinema-accent" />
                        <span>
                          {booking.cinemaName} • <strong>{booking.hallName}</strong>
                        </span>
                      </p>
                      <p className="flex items-center gap-2">
                        <Clock className="h-4 w-4 shrink-0 text-cinema-accent" />
                        <span>{formatDateTime(booking.startTime)}</span>
                      </p>
                    </div>

                    <div className="mt-4 flex flex-wrap items-center gap-2">
                      <span className="text-xs text-slate-400">Ghế:</span>
                      {booking.seats.map((seat) => (
                        <span
                          key={seat.code}
                          className="rounded-lg border border-cinema-border bg-cinema-elevated px-2.5 py-0.5 text-xs font-bold text-white"
                        >
                          {seat.code}
                        </span>
                      ))}
                    </div>

                    <div className="mt-5 flex flex-wrap items-center justify-between gap-3 border-t border-cinema-border/70 pt-4">
                      <div>
                        <span className="text-xs text-slate-400">Tổng tiền</span>
                        <p className="text-lg font-extrabold text-amber-400">
                          {formatVnd(booking.totalAmount)}
                        </p>
                      </div>

                      {booking.status === 'PENDING' && (
                        <Link
                          to={`/checkout/${booking.id}`}
                          className="inline-flex items-center gap-1.5 rounded-xl bg-amber-500 px-4 py-2 text-xs font-bold text-slate-950 transition hover:bg-amber-400"
                        >
                          Tiếp tục thanh toán
                          <ArrowRight className="h-3.5 w-3.5" />
                        </Link>
                      )}
                    </div>
                  </div>

                  {/* Right: QR Stub for Confirmed / Checked-in */}
                  {hasQr && booking.ticketCode && (
                    <div className="flex flex-col items-center justify-center border-t border-dashed border-cinema-border bg-cinema-elevated/60 p-6 md:w-56 md:border-l md:border-t-0">
                      <button
                        type="button"
                        onClick={() => setQrModalBooking(booking)}
                        className="group flex flex-col items-center rounded-2xl bg-white p-3 transition hover:scale-105"
                        title="Nhấn để phóng to mã QR"
                      >
                        <QRCodeSVG value={booking.ticketCode} size={112} level="M" />
                      </button>
                      <p className="mt-2.5 font-mono text-xs font-bold tracking-wider text-white">
                        {booking.ticketCode}
                      </p>
                      <button
                        type="button"
                        onClick={() => setQrModalBooking(booking)}
                        className="mt-1 inline-flex items-center gap-1 text-[11px] text-slate-400 hover:text-cinema-accent"
                      >
                        <QrCode className="h-3 w-3" />
                        Phóng to QR
                      </button>
                    </div>
                  )}
                </div>
              </article>
            );
          })}
        </div>
      )}

      {/* Enlarged QR Modal */}
      {qrModalBooking && qrModalBooking.ticketCode && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4 backdrop-blur-sm"
          onClick={() => setQrModalBooking(null)}
        >
          <div
            className="relative w-full max-w-sm rounded-3xl border border-cinema-border bg-cinema-surface p-6 text-center shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <button
              type="button"
              onClick={() => setQrModalBooking(null)}
              className="absolute right-4 top-4 rounded-xl p-1.5 text-slate-400 hover:bg-white/10 hover:text-white"
              aria-label="Đóng"
            >
              <X className="h-5 w-5" />
            </button>
            <h3 className="pr-6 text-lg font-bold text-white">{qrModalBooking.movieTitle}</h3>
            <p className="mt-1 text-xs text-slate-400">
              {qrModalBooking.cinemaName} • {qrModalBooking.hallName} •{' '}
              {formatDateTime(qrModalBooking.startTime)}
            </p>
            <div className="mx-auto mt-5 inline-flex flex-col items-center rounded-2xl bg-white p-5">
              <QRCodeSVG value={qrModalBooking.ticketCode} size={220} level="M" />
              <span className="mt-3 font-mono text-sm font-extrabold tracking-widest text-slate-900">
                {qrModalBooking.ticketCode}
              </span>
            </div>
            <p className="mt-4 text-xs text-slate-400">
              Ghế: <strong className="text-white">{qrModalBooking.seats.map((s) => s.code).join(', ')}</strong>
            </p>
          </div>
        </div>
      )}
    </div>
  );
};
