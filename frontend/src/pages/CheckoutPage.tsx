import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { QRCodeSVG } from 'qrcode.react';
import {
  AlertCircle,
  CheckCircle2,
  Clock,
  CreditCard,
  MapPin,
  Ticket,
  XCircle,
} from 'lucide-react';
import {
  cancelBooking,
  checkoutBookingPayment,
  fetchBookingById,
} from '../api/endpoints';
import { Spinner } from '../components/Spinner';
import { StatusBadge } from '../components/StatusBadge';
import { useToast } from '../components/ToastContext';
import { formatDateTime, formatVnd, generateUuid } from '../utils/format';

function formatCountdown(secondsLeft: number): string {
  const clamped = Math.max(0, secondsLeft);
  const mins = Math.floor(clamped / 60);
  const secs = clamped % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

export const CheckoutPage: React.FC = () => {
  const { bookingId } = useParams<{ bookingId: string }>();
  const queryClient = useQueryClient();
  const { addToast } = useToast();

  const [isProcessing, setIsProcessing] = useState(false);
  const [isCancelling, setIsCancelling] = useState(false);
  const [nowMs, setNowMs] = useState(() => Date.now());

  // Separate idempotency keys per simulated outcome so switching buttons never triggers 422
  const idempotencyKeysRef = useRef<{ SUCCESS: string; FAIL: string }>({
    SUCCESS: generateUuid(),
    FAIL: generateUuid(),
  });

  const bookingQuery = useQuery({
    queryKey: ['booking', bookingId],
    queryFn: () => fetchBookingById(bookingId!, isProcessing),
    enabled: Boolean(bookingId),
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      if (status && status !== 'PENDING') {
        return false;
      }
      return isProcessing ? 1000 : false;
    },
  });

  const booking = bookingQuery.data;

  // Countdown tick while PENDING
  useEffect(() => {
    if (!booking || booking.status !== 'PENDING' || !booking.expiresAt) {
      return;
    }
    const timer = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [booking]);

  // Stop processing spinner once terminal state is reached
  useEffect(() => {
    if (!booking || !isProcessing) return;
    if (booking.status === 'CONFIRMED') {
      setIsProcessing(false);
      queryClient.invalidateQueries({ queryKey: ['my-bookings'] });
      addToast({
        variant: 'success',
        title: 'Thanh toán thành công!',
        message: 'Vé điện tử của bạn đã sẵn sàng.',
      });
    } else if (booking.status === 'CANCELLED' || booking.status === 'EXPIRED') {
      setIsProcessing(false);
      queryClient.invalidateQueries({ queryKey: ['my-bookings'] });
      addToast({
        variant: 'error',
        title: booking.status === 'EXPIRED' ? 'Đơn đặt vé đã hết hạn' : 'Thanh toán thất bại',
        message: 'Ghế đã được giải phóng. Bạn có thể chọn ghế và đặt lại.',
      });
    }
  }, [booking, isProcessing, queryClient, addToast]);

  const secondsLeft = useMemo(() => {
    if (!booking?.expiresAt) return null;
    const expiresMs = new Date(booking.expiresAt).getTime();
    if (Number.isNaN(expiresMs)) return null;
    return Math.max(0, Math.floor((expiresMs - nowMs) / 1000));
  }, [booking?.expiresAt, nowMs]);

  // Refetch once countdown hits 0 so UI reflects EXPIRED status
  useEffect(() => {
    if (booking?.status === 'PENDING' && secondsLeft === 0) {
      const t = window.setTimeout(() => bookingQuery.refetch(), 1500);
      return () => window.clearTimeout(t);
    }
  }, [booking?.status, secondsLeft, bookingQuery]);

  const handleCheckout = async (simulate: 'SUCCESS' | 'FAIL') => {
    if (!bookingId) return;
    setIsProcessing(true);
    try {
      await checkoutBookingPayment(
        bookingId,
        { method: 'MOCK_CARD', simulate },
        idempotencyKeysRef.current[simulate]
      );
      bookingQuery.refetch();
    } catch {
      setIsProcessing(false);
    }
  };

  const handleCancel = async () => {
    if (!bookingId) return;
    setIsCancelling(true);
    try {
      await cancelBooking(bookingId);
      addToast({
        variant: 'info',
        title: 'Đã hủy đặt vé',
        message: 'Các ghế bạn giữ đã được trả lại hệ thống.',
      });
      await bookingQuery.refetch();
      queryClient.invalidateQueries({ queryKey: ['my-bookings'] });
    } finally {
      setIsCancelling(false);
    }
  };

  if (bookingQuery.isLoading) {
    return (
      <div className="flex min-h-[60vh] flex-col items-center justify-center gap-3">
        <Spinner size="lg" />
        <p className="text-sm text-slate-400">Đang tải thông tin đơn đặt vé...</p>
      </div>
    );
  }

  if (!booking) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <AlertCircle className="mx-auto h-12 w-12 text-rose-400" />
        <h1 className="mt-4 text-xl font-bold text-white">Không tìm thấy đơn đặt vé</h1>
        <Link to="/" className="mt-4 inline-block text-sm text-cinema-accent hover:underline">
          Về trang chủ
        </Link>
      </div>
    );
  }

  const isExpiredTimer = booking.status === 'PENDING' && secondsLeft === 0;
  const isUrgent = secondsLeft !== null && secondsLeft < 120;

  return (
    <div className="mx-auto max-w-4xl px-4 py-8 sm:px-6 lg:px-8">
      <div className="mb-6 flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-extrabold text-white sm:text-3xl">Thanh toán đơn đặt vé</h1>
          <p className="mt-1 font-mono text-xs text-slate-400">Mã đơn: {booking.id}</p>
        </div>
        <StatusBadge status={booking.status} className="px-3.5 py-1 text-sm" />
      </div>

      {/* Countdown Banner for PENDING */}
      {booking.status === 'PENDING' && secondsLeft !== null && (
        <div
          className={`mb-6 flex flex-wrap items-center justify-between gap-4 rounded-2xl border p-4 sm:px-6 ${
            isUrgent
              ? 'border-rose-500/50 bg-rose-500/10 text-rose-200'
              : 'border-amber-500/40 bg-amber-500/10 text-amber-200'
          }`}
        >
          <div className="flex items-center gap-3">
            <Clock className={`h-5 w-5 ${isUrgent ? 'animate-pulse text-rose-400' : 'text-amber-400'}`} />
            <div>
              <p className="text-sm font-semibold">
                {isExpiredTimer ? 'Đã hết thời gian giữ ghế' : 'Thời gian giữ ghế còn lại'}
              </p>
              <p className="text-xs opacity-80">
                Vui lòng hoàn tất thanh toán trước khi hết giờ để không bị hủy ghế.
              </p>
            </div>
          </div>
          <span className="font-mono text-3xl font-extrabold tracking-wider text-white">
            {formatCountdown(secondsLeft)}
          </span>
        </div>
      )}

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[1fr_340px]">
        {/* Booking Summary Card */}
        <section className="rounded-3xl border border-cinema-border bg-cinema-surface p-6">
          <h2 className="text-lg font-bold text-white">{booking.movieTitle}</h2>
          <div className="mt-3 space-y-2 text-sm text-slate-300">
            <p className="flex items-center gap-2">
              <MapPin className="h-4 w-4 text-cinema-accent" />
              <span>
                {booking.cinemaName} — <strong>{booking.hallName}</strong>
              </span>
            </p>
            <p className="flex items-center gap-2">
              <Clock className="h-4 w-4 text-cinema-accent" />
              <span>{formatDateTime(booking.startTime)}</span>
            </p>
          </div>

          <div className="my-5 border-t border-cinema-border/70" />

          <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-400">
            Chi tiết ghế ({booking.seats.length})
          </h3>
          <ul className="mt-3 space-y-2">
            {booking.seats.map((seat) => (
              <li
                key={seat.code}
                className="flex items-center justify-between rounded-xl bg-cinema-elevated px-4 py-2.5 text-sm"
              >
                <div className="flex items-center gap-2.5">
                  <span className="rounded-md bg-cinema-accent/20 px-2.5 py-0.5 text-xs font-bold text-rose-300">
                    {seat.code}
                  </span>
                  <span className="text-xs text-slate-400">{seat.type}</span>
                </div>
                <span className="font-semibold text-white">{formatVnd(seat.price)}</span>
              </li>
            ))}
          </ul>

          <div className="mt-5 flex items-center justify-between border-t border-cinema-border/70 pt-4">
            <span className="text-base font-medium text-slate-300">Tổng thanh toán</span>
            <span className="text-2xl font-extrabold text-amber-400">
              {formatVnd(booking.totalAmount)}
            </span>
          </div>
        </section>

        {/* Payment Action / Status Card */}
        <section className="flex flex-col justify-between rounded-3xl border border-cinema-border bg-cinema-surface p-6">
          {booking.status === 'PENDING' && (
            <div>
              <div className="flex items-center gap-2.5">
                <CreditCard className="h-5 w-5 text-cinema-accent" />
                <h2 className="text-base font-bold text-white">Cổng thanh toán mô phỏng</h2>
              </div>
              <p className="mt-2 text-xs leading-relaxed text-slate-400">
                Chọn kết quả thanh toán để mô phỏng quy trình xử lý bất đồng bộ (Webhook + Saga).
              </p>

              {isProcessing ? (
                <div className="mt-8 flex flex-col items-center rounded-2xl border border-cinema-border bg-cinema-elevated p-6 text-center">
                  <Spinner size="lg" />
                  <p className="mt-4 text-sm font-semibold text-white">
                    Đang xử lý thanh toán...
                  </p>
                  <p className="mt-1 text-xs text-slate-400">
                    Hệ thống đang chờ xác nhận từ cổng thanh toán.
                  </p>
                </div>
              ) : (
                <div className="mt-6 space-y-3">
                  <button
                    type="button"
                    disabled={isExpiredTimer || isCancelling}
                    onClick={() => handleCheckout('SUCCESS')}
                    className="flex w-full items-center justify-center gap-2 rounded-2xl bg-emerald-600 py-3.5 text-sm font-bold text-white shadow-lg shadow-emerald-600/20 transition hover:bg-emerald-500 disabled:cursor-not-allowed disabled:opacity-40"
                  >
                    <CheckCircle2 className="h-4 w-4" />
                    Thanh toán thành công
                  </button>

                  <button
                    type="button"
                    disabled={isExpiredTimer || isCancelling}
                    onClick={() => handleCheckout('FAIL')}
                    className="flex w-full items-center justify-center gap-2 rounded-2xl border border-amber-500/40 bg-amber-500/10 py-3 text-sm font-semibold text-amber-300 transition hover:bg-amber-500/20 disabled:cursor-not-allowed disabled:opacity-40"
                  >
                    <XCircle className="h-4 w-4" />
                    Mô phỏng thất bại
                  </button>

                  <div className="pt-3">
                    <button
                      type="button"
                      disabled={isCancelling}
                      onClick={handleCancel}
                      className="flex w-full items-center justify-center gap-2 rounded-2xl border border-cinema-border py-2.5 text-xs font-semibold text-slate-400 transition hover:border-rose-500/40 hover:bg-rose-500/10 hover:text-rose-300 disabled:opacity-40"
                    >
                      {isCancelling ? <Spinner size="sm" /> : null}
                      Hủy đặt vé
                    </button>
                  </div>
                </div>
              )}
            </div>
          )}

          {(booking.status === 'CONFIRMED' || booking.status === 'CHECKED_IN') && (
            <div className="flex flex-col items-center text-center">
              <CheckCircle2 className="h-12 w-12 text-emerald-400" />
              <h2 className="mt-3 text-lg font-bold text-white">Đặt vé thành công!</h2>
              <p className="mt-1 text-xs text-slate-400">
                Xuất trình mã QR này tại quầy soát vé khi đến rạp.
              </p>

              {booking.ticketCode && (
                <div className="mt-5 flex flex-col items-center rounded-2xl bg-white p-4">
                  <QRCodeSVG value={booking.ticketCode} size={156} level="M" />
                  <span className="mt-2 font-mono text-xs font-bold tracking-wider text-slate-900">
                    {booking.ticketCode}
                  </span>
                </div>
              )}

              <Link
                to="/my-tickets"
                className="mt-6 inline-flex w-full items-center justify-center gap-2 rounded-2xl bg-cinema-accent py-3 text-sm font-bold text-white transition hover:bg-cinema-accentHover"
              >
                <Ticket className="h-4 w-4" />
                Xem vé của tôi
              </Link>
            </div>
          )}

          {(booking.status === 'CANCELLED' || booking.status === 'EXPIRED') && (
            <div className="flex flex-col items-center py-4 text-center">
              <XCircle className="h-12 w-12 text-rose-400" />
              <h2 className="mt-3 text-lg font-bold text-white">
                {booking.status === 'EXPIRED' ? 'Đơn đặt vé đã hết hạn' : 'Đơn đặt vé đã bị hủy'}
              </h2>
              <p className="mt-1.5 text-xs text-slate-400">
                Các ghế đã được trả về trạng thái trống. Bạn có thể chọn suất chiếu và đặt lại.
              </p>
              <Link
                to={`/showtimes/${booking.showtimeId}/seats`}
                className="mt-6 inline-flex w-full items-center justify-center rounded-2xl bg-cinema-accent py-3 text-sm font-bold text-white transition hover:bg-cinema-accentHover"
              >
                Chọn ghế lại
              </Link>
              <Link to="/" className="mt-3 text-xs text-slate-400 hover:text-white">
                Về trang chủ
              </Link>
            </div>
          )}
        </section>
      </div>
    </div>
  );
};
