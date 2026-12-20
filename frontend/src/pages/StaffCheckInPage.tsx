import React, { useState } from 'react';
import { CheckCircle2, Clock, MapPin, QrCode, Search, XCircle } from 'lucide-react';
import { checkInTicket } from '../api/endpoints';
import { ApiError } from '../api/client';
import { BookingDto } from '../api/types';
import { Spinner } from '../components/Spinner';
import { StatusBadge } from '../components/StatusBadge';
import { formatDateTime } from '../utils/format';

interface CheckInAttempt {
  code: string;
  success: boolean;
  booking?: BookingDto;
  errorMessage?: string;
  at: string;
}

export const StaffCheckInPage: React.FC = () => {
  const [ticketCode, setTicketCode] = useState('');
  const [loading, setLoading] = useState(false);
  const [latest, setLatest] = useState<CheckInAttempt | null>(null);
  const [history, setHistory] = useState<CheckInAttempt[]>([]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const cleaned = ticketCode.trim();
    if (!cleaned) return;

    setLoading(true);
    try {
      const booking = await checkInTicket(cleaned);
      const attempt: CheckInAttempt = {
        code: cleaned,
        success: true,
        booking,
        at: new Date().toISOString(),
      };
      setLatest(attempt);
      setHistory((prev) => [attempt, ...prev.slice(0, 9)]);
      setTicketCode('');
    } catch (err) {
      const msg =
        err instanceof ApiError
          ? err.problem.detail || err.message
          : 'Không thể check-in mã vé này.';
      const attempt: CheckInAttempt = {
        code: cleaned,
        success: false,
        errorMessage: msg,
        at: new Date().toISOString(),
      };
      setLatest(attempt);
      setHistory((prev) => [attempt, ...prev.slice(0, 9)]);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="mx-auto max-w-3xl px-4 py-8 sm:px-6 lg:px-8">
      <div className="mb-8">
        <h1 className="text-2xl font-extrabold text-white sm:text-3xl">Soát vé (Check-in)</h1>
        <p className="mt-1 text-sm text-slate-400">
          Nhập hoặc quét mã vé của khách hàng để xác nhận vào rạp
        </p>
      </div>

      {/* Input Card */}
      <form
        onSubmit={handleSubmit}
        className="rounded-3xl border border-cinema-border bg-cinema-surface p-6 shadow-card"
      >
        <label htmlFor="ticket-code" className="mb-2 block text-xs font-semibold uppercase tracking-wider text-slate-400">
          Mã vé (Ticket Code)
        </label>
        <div className="flex flex-col gap-3 sm:flex-row">
          <div className="relative flex-1">
            <QrCode className="pointer-events-none absolute left-4 top-1/2 h-5 w-5 -translate-y-1/2 text-slate-400" />
            <input
              id="ticket-code"
              type="text"
              autoFocus
              value={ticketCode}
              onChange={(e) => setTicketCode(e.target.value)}
              placeholder="VD: CINE-XXXX-XXXX"
              className="w-full rounded-2xl border border-cinema-border bg-cinema-bg py-3.5 pl-12 pr-4 font-mono text-base font-bold uppercase tracking-wider text-white placeholder-slate-500 outline-none transition focus:border-cinema-accent focus:ring-2 focus:ring-cinema-accent/30"
            />
          </div>
          <button
            type="submit"
            disabled={loading || !ticketCode.trim()}
            className="inline-flex items-center justify-center gap-2 rounded-2xl bg-cinema-accent px-6 py-3.5 text-sm font-bold text-white shadow-lg shadow-cinema-accent/25 transition hover:bg-cinema-accentHover disabled:cursor-not-allowed disabled:opacity-40"
          >
            {loading ? <Spinner size="sm" /> : <Search className="h-4 w-4" />}
            Xác nhận Check-in
          </button>
        </div>
      </form>

      {/* Latest Result */}
      {latest && (
        <div
          className={`mt-6 rounded-3xl border p-6 ${
            latest.success
              ? 'border-emerald-500/40 bg-emerald-500/10'
              : 'border-rose-500/40 bg-rose-500/10'
          }`}
        >
          {latest.success && latest.booking ? (
            <div>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2.5 text-emerald-300">
                  <CheckCircle2 className="h-6 w-6" />
                  <h2 className="text-lg font-extrabold">Check-in hợp lệ!</h2>
                </div>
                <StatusBadge status={latest.booking.status} />
              </div>

              <div className="mt-4 rounded-2xl border border-white/10 bg-cinema-bg/70 p-4">
                <p className="text-lg font-bold text-white">{latest.booking.movieTitle}</p>
                <div className="mt-2 space-y-1 text-sm text-slate-300">
                  <p className="flex items-center gap-2">
                    <MapPin className="h-4 w-4 text-cinema-accent" />
                    {latest.booking.cinemaName} — <strong>{latest.booking.hallName}</strong>
                  </p>
                  <p className="flex items-center gap-2">
                    <Clock className="h-4 w-4 text-cinema-accent" />
                    {formatDateTime(latest.booking.startTime)}
                  </p>
                </div>
                <div className="mt-3 flex flex-wrap items-center gap-2">
                  <span className="text-xs text-slate-400">Ghế:</span>
                  {latest.booking.seats.map((s) => (
                    <span
                      key={s.code}
                      className="rounded-md bg-emerald-500/20 px-2.5 py-0.5 font-mono text-xs font-bold text-emerald-200"
                    >
                      {s.code}
                    </span>
                  ))}
                </div>
              </div>
            </div>
          ) : (
            <div className="flex items-start gap-3 text-rose-200">
              <XCircle className="mt-0.5 h-6 w-6 shrink-0 text-rose-400" />
              <div>
                <h2 className="text-base font-bold text-rose-100">
                  Check-in không thành công ({latest.code})
                </h2>
                <p className="mt-1 text-sm text-rose-200/90">{latest.errorMessage}</p>
              </div>
            </div>
          )}
        </div>
      )}

      {/* Session History */}
      {history.length > 0 && (
        <section className="mt-8 rounded-3xl border border-cinema-border bg-cinema-surface p-6">
          <h3 className="text-sm font-bold uppercase tracking-wider text-slate-400">
            Lịch sử soát vé phiên này
          </h3>
          <ul className="mt-4 divide-y divide-cinema-border/60">
            {history.map((item, idx) => (
              <li key={`${item.code}-${idx}`} className="flex items-center justify-between py-3 text-sm">
                <div className="flex items-center gap-3">
                  {item.success ? (
                    <CheckCircle2 className="h-4 w-4 text-emerald-400" />
                  ) : (
                    <XCircle className="h-4 w-4 text-rose-400" />
                  )}
                  <div>
                    <span className="font-mono font-bold text-white">{item.code}</span>
                    <span className="ml-2 text-xs text-slate-400">
                      {item.success && item.booking
                        ? `${item.booking.movieTitle} (${item.booking.seats.map((s) => s.code).join(', ')})`
                        : item.errorMessage}
                    </span>
                  </div>
                </div>
                <span className="text-xs text-slate-500">{formatDateTime(item.at)}</span>
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  );
};
