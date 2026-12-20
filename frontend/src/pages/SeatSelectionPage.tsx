import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  AlertTriangle,
  ArrowLeft,
  Clock,
  Flame,
  Hourglass,
  LogIn,
  MapPin,
  Radio,
  Ticket,
  Users,
} from 'lucide-react';
import {
  createBooking,
  fetchQueueStatus,
  fetchShowtimeSeats,
  joinShowtimeQueue,
} from '../api/endpoints';
import { ApiError } from '../api/client';
import { SeatAvailabilityDto, SeatUpdateMessage } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { Spinner } from '../components/Spinner';
import { useToast } from '../components/ToastContext';
import { useSeatUpdates } from '../hooks/useSeatUpdates';
import { formatDateTime, formatVnd, generateUuid } from '../utils/format';

const MAX_SEATS_PER_BOOKING = 8;

function queueStorageKey(showtimeId: number): string {
  return `cinema:queue-token:${showtimeId}`;
}

export const SeatSelectionPage: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const showtimeId = Number(id);
  const navigate = useNavigate();
  const { isAuthenticated, login } = useAuth();
  const { addToast } = useToast();

  const [seats, setSeats] = useState<SeatAvailabilityDto[]>([]);
  const [selectedCodes, setSelectedCodes] = useState<string[]>([]);
  const [conflictCodes, setConflictCodes] = useState<string[]>([]);
  const [conflictBanner, setConflictBanner] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [idempotencyKey, setIdempotencyKey] = useState<string>(() => generateUuid());

  // Virtual queue state for hot showtimes
  const [queueToken, setQueueToken] = useState<string | null>(() => {
    if (!Number.isFinite(showtimeId)) return null;
    return sessionStorage.getItem(queueStorageKey(showtimeId));
  });
  const [queueAdmitted, setQueueAdmitted] = useState<boolean>(false);
  const [queuePosition, setQueuePosition] = useState<number | null>(null);
  const [estimatedWait, setEstimatedWait] = useState<number | null>(null);
  const [joiningQueue, setJoiningQueue] = useState<boolean>(false);

  const seatsQuery = useQuery({
    queryKey: ['showtime-seats', showtimeId],
    queryFn: () => fetchShowtimeSeats(showtimeId),
    enabled: Number.isFinite(showtimeId) && showtimeId > 0,
    refetchOnWindowFocus: false,
  });

  useEffect(() => {
    if (seatsQuery.data?.seats) {
      setSeats(seatsQuery.data.seats);
    }
  }, [seatsQuery.data]);

  const showtime = seatsQuery.data?.showtime;
  const isHot = Boolean(showtime?.hot);

  // If hot showtime and we already have a stored token, verify its admission status
  useEffect(() => {
    if (!isHot || !isAuthenticated || !queueToken || queueAdmitted) {
      return;
    }

    let cancelled = false;
    const poll = async () => {
      try {
        const st = await fetchQueueStatus(showtimeId, queueToken);
        if (cancelled) return;
        setQueuePosition(st.position);
        setEstimatedWait(st.estimatedWaitSeconds);
        if (st.admitted) {
          setQueueAdmitted(true);
          addToast({
            variant: 'success',
            title: 'Đã đến lượt của bạn!',
            message: 'Bạn có thể chọn ghế và đặt vé cho suất chiếu Hot này.',
          });
        }
      } catch {
        // Token may have expired; clear so user can re-join
        if (!cancelled) {
          sessionStorage.removeItem(queueStorageKey(showtimeId));
          setQueueToken(null);
          setQueuePosition(null);
          setEstimatedWait(null);
        }
      }
    };

    poll();
    const timer = window.setInterval(poll, 2000);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [isHot, isAuthenticated, queueToken, queueAdmitted, showtimeId, addToast]);

  const handleJoinQueue = async () => {
    if (!isAuthenticated) {
      login(window.location.href);
      return;
    }
    setJoiningQueue(true);
    try {
      const res = await joinShowtimeQueue(showtimeId);
      setQueueToken(res.token);
      sessionStorage.setItem(queueStorageKey(showtimeId), res.token);
      setQueuePosition(res.position);
      setQueueAdmitted(res.admitted);
      if (res.admitted) {
        addToast({
          variant: 'success',
          title: 'Vào phòng chọn ghế thành công',
          message: 'Bạn đã được cấp lượt đặt vé cho suất chiếu Hot.',
        });
      }
    } finally {
      setJoiningQueue(false);
    }
  };

  // Live STOMP updates
  const handleSeatUpdate = useCallback(
    (msg: SeatUpdateMessage) => {
      if (msg.showtimeId && msg.showtimeId !== showtimeId) return;
      const updatedSet = new Set(msg.seatCodes);

      setSeats((prev) =>
        prev.map((seat) =>
          updatedSet.has(seat.code) ? { ...seat, status: msg.status } : seat
        )
      );

      if (msg.status !== 'AVAILABLE') {
        setSelectedCodes((prev) => {
          const stolen = prev.filter((code) => updatedSet.has(code));
          if (stolen.length > 0) {
            setConflictCodes((c) => Array.from(new Set([...c, ...stolen])));
            addToast({
              variant: 'warning',
              title: 'Ghế vừa có người khác chọn',
              message: `Ghế ${stolen.join(', ')} đã chuyển sang trạng thái ${
                msg.status === 'SOLD' ? 'đã bán' : 'đang được giữ'
              }.`,
            });
            return prev.filter((code) => !updatedSet.has(code));
          }
          return prev;
        });
      } else {
        setConflictCodes((prev) => prev.filter((code) => !updatedSet.has(code)));
      }
    },
    [showtimeId, addToast]
  );

  const wsState = useSeatUpdates(
    Number.isFinite(showtimeId) && showtimeId > 0 ? showtimeId : undefined,
    handleSeatUpdate
  );

  // Reset Idempotency-Key whenever seat selection changes
  useEffect(() => {
    setIdempotencyKey(generateUuid());
  }, [selectedCodes.join(',')]);

  const rows = useMemo(() => {
    const grouped = new Map<string, SeatAvailabilityDto[]>();
    for (const seat of seats) {
      const list = grouped.get(seat.row) ?? [];
      list.push(seat);
      grouped.set(seat.row, list);
    }
    return Array.from(grouped.entries())
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([row, list]) => ({
        row,
        seats: list.sort((a, b) => a.number - b.number),
      }));
  }, [seats]);

  const selectedSeatObjects = useMemo(() => {
    const map = new Map(seats.map((s) => [s.code, s]));
    return selectedCodes
      .map((code) => map.get(code))
      .filter((s): s is SeatAvailabilityDto => Boolean(s));
  }, [seats, selectedCodes]);

  const totalAmount = useMemo(
    () => selectedSeatObjects.reduce((sum, s) => sum + s.price, 0),
    [selectedSeatObjects]
  );

  const toggleSeat = (seat: SeatAvailabilityDto) => {
    if (seat.status !== 'AVAILABLE') return;
    setConflictBanner(null);
    setConflictCodes((prev) => prev.filter((c) => c !== seat.code));

    setSelectedCodes((prev) => {
      if (prev.includes(seat.code)) {
        return prev.filter((c) => c !== seat.code);
      }
      if (prev.length >= MAX_SEATS_PER_BOOKING) {
        addToast({
          variant: 'warning',
          title: 'Giới hạn số ghế',
          message: `Bạn chỉ có thể chọn tối đa ${MAX_SEATS_PER_BOOKING} ghế cho mỗi đơn đặt vé.`,
        });
        return prev;
      }
      return [...prev, seat.code];
    });
  };

  const handleHoldSeats = async () => {
    if (!isAuthenticated) {
      login(window.location.href);
      return;
    }
    if (selectedCodes.length === 0) return;

    setSubmitting(true);
    setConflictBanner(null);
    try {
      const booking = await createBooking(
        { showtimeId, seatCodes: selectedCodes },
        idempotencyKey,
        isHot ? (queueToken ?? undefined) : undefined
      );
      addToast({
        variant: 'success',
        title: 'Giữ ghế thành công!',
        message: 'Vui lòng hoàn tất thanh toán trước khi hết thời gian giữ ghế.',
      });
      navigate(`/checkout/${booking.id}`);
    } catch (err) {
      if (err instanceof ApiError && err.status === 409) {
        const unavailable = Array.isArray(err.problem.unavailableSeats)
          ? err.problem.unavailableSeats
          : selectedCodes;
        setConflictCodes(unavailable);
        setSelectedCodes((prev) => prev.filter((c) => !unavailable.includes(c)));
        setConflictBanner(
          `Ghế ${unavailable.join(', ')} không còn trống. Vui lòng chọn ghế khác.`
        );
        seatsQuery.refetch();
      } else if (err instanceof ApiError) {
        addToast({
          variant: 'error',
          title: err.problem.title || 'Không thể giữ ghế',
          message: err.problem.detail || err.message,
        });
        // If hot queue token rejected, reset waiting room
        if (isHot && (err.status === 403 || err.status === 428 || err.problem.code?.includes('QUEUE'))) {
          sessionStorage.removeItem(queueStorageKey(showtimeId));
          setQueueToken(null);
          setQueueAdmitted(false);
        }
      }
    } finally {
      setSubmitting(false);
    }
  };

  if (seatsQuery.isLoading) {
    return (
      <div className="flex min-h-[60vh] flex-col items-center justify-center gap-3">
        <Spinner size="lg" />
        <p className="text-sm text-slate-400">Đang tải sơ đồ ghế...</p>
      </div>
    );
  }

  if (!showtime) {
    return (
      <div className="mx-auto max-w-3xl px-4 py-16 text-center">
        <p className="text-lg font-semibold text-white">Không tìm thấy suất chiếu.</p>
        <Link to="/" className="mt-4 inline-block text-sm text-cinema-accent hover:underline">
          ← Quay lại trang chủ
        </Link>
      </div>
    );
  }

  const waitingRoomRequired = isHot && !queueAdmitted;

  return (
    <div className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
      {/* Top Bar */}
      <div className="mb-6 flex flex-wrap items-center justify-between gap-4">
        <Link
          to={`/movies/${showtime.movieId}`}
          className="inline-flex items-center gap-2 text-sm font-medium text-slate-400 transition hover:text-white"
        >
          <ArrowLeft className="h-4 w-4" />
          Quay lại lịch chiếu
        </Link>

        <div className="flex items-center gap-2.5">
          {isHot && (
            <span className="inline-flex items-center gap-1 rounded-full border border-amber-500/40 bg-amber-500/15 px-3 py-1 text-xs font-bold text-amber-300">
              <Flame className="h-3.5 w-3.5" />
              Suất chiếu Hot
            </span>
          )}
          <span
            className={`inline-flex items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-medium ${
              wsState === 'connected'
                ? 'border-emerald-500/30 bg-emerald-500/10 text-emerald-300'
                : 'border-slate-600/40 bg-slate-800/60 text-slate-400'
            }`}
          >
            <Radio
              className={`h-3.5 w-3.5 ${wsState === 'connected' ? 'animate-pulse text-emerald-400' : ''}`}
            />
            {wsState === 'connected' ? 'Cập nhật trực tiếp' : 'Đang kết nối...'}
          </span>
        </div>
      </div>

      {/* Waiting Room Gate for Hot Showtimes */}
      {waitingRoomRequired ? (
        <div className="mx-auto my-8 max-w-xl overflow-hidden rounded-3xl border border-amber-500/40 bg-gradient-to-b from-[#1f1610] to-cinema-surface p-8 text-center shadow-2xl">
          <div className="mx-auto flex h-16 w-16 items-center justify-center rounded-2xl bg-amber-500/15 text-amber-400">
            {queueToken ? <Hourglass className="h-8 w-8 animate-pulse" /> : <Flame className="h-8 w-8" />}
          </div>
          <h1 className="mt-5 text-2xl font-extrabold text-white">Phòng chờ suất chiếu Hot</h1>
          <p className="mt-2 text-sm text-slate-300">
            <strong className="text-white">{showtime.movieTitle}</strong> • {showtime.cinemaName} (
            {showtime.hallName}) • {formatDateTime(showtime.startTime)}
          </p>

          {!isAuthenticated ? (
            <div className="mt-6 rounded-2xl border border-cinema-border bg-cinema-bg/70 p-5">
              <p className="text-sm text-slate-300">
                Suất chiếu này có lượng truy cập rất cao. Vui lòng đăng nhập để tham gia hàng chờ
                đặt vé.
              </p>
              <button
                type="button"
                onClick={() => login(window.location.href)}
                className="mt-4 inline-flex items-center gap-2 rounded-xl bg-cinema-accent px-6 py-3 text-sm font-semibold text-white shadow-lg shadow-cinema-accent/25 transition hover:bg-cinema-accentHover"
              >
                <LogIn className="h-4 w-4" />
                Đăng nhập để vào hàng chờ
              </button>
            </div>
          ) : !queueToken ? (
            <div className="mt-6">
              <p className="text-sm text-slate-400">
                Nhấn nút bên dưới để nhận số thứ tự trong hàng chờ ảo. Hệ thống sẽ tự động mở sơ đồ
                ghế ngay khi đến lượt bạn.
              </p>
              <button
                type="button"
                disabled={joiningQueue}
                onClick={handleJoinQueue}
                className="mt-5 inline-flex items-center gap-2 rounded-xl bg-amber-500 px-6 py-3 text-sm font-bold text-slate-950 shadow-lg shadow-amber-500/20 transition hover:bg-amber-400 disabled:opacity-60"
              >
                {joiningQueue ? <Spinner size="sm" /> : <Users className="h-4 w-4" />}
                Tham gia hàng chờ
              </button>
            </div>
          ) : (
            <div className="mt-6 space-y-4 rounded-2xl border border-amber-500/30 bg-cinema-bg/80 p-6">
              <div className="grid grid-cols-2 gap-4">
                <div className="rounded-xl bg-cinema-surface p-4">
                  <p className="text-xs text-slate-400">Vị trí của bạn</p>
                  <p className="mt-1 text-3xl font-extrabold text-amber-400">
                    #{queuePosition ?? '...'}
                  </p>
                </div>
                <div className="rounded-xl bg-cinema-surface p-4">
                  <p className="text-xs text-slate-400">Ước tính chờ</p>
                  <p className="mt-1 text-3xl font-extrabold text-white">
                    {estimatedWait !== null ? `${estimatedWait}s` : '...'}
                  </p>
                </div>
              </div>
              <div className="flex items-center justify-center gap-2 text-xs text-slate-400">
                <Spinner size="sm" />
                <span>Đang tự động cập nhật trạng thái hàng chờ... Vui lòng không tắt trang.</span>
              </div>
            </div>
          )}
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-8 lg:grid-cols-[1fr_360px]">
          {/* Seat Map Panel */}
          <div className="rounded-3xl border border-cinema-border bg-cinema-surface p-5 sm:p-8">
            {conflictBanner && (
              <div className="mb-6 flex items-start gap-3 rounded-2xl border border-red-500/40 bg-red-500/10 p-4 text-sm text-red-200">
                <AlertTriangle className="mt-0.5 h-5 w-5 shrink-0 text-red-400" />
                <div>
                  <p className="font-semibold text-red-100">Xung đột chọn ghế (409)</p>
                  <p className="mt-0.5 text-xs text-red-200/90">{conflictBanner}</p>
                </div>
              </div>
            )}

            {/* Screen indicator */}
            <div className="mx-auto mb-10 max-w-2xl text-center">
              <div className="cinema-screen mx-auto h-2.5 w-4/5 rounded-t-full" />
              <p className="mt-3 text-xs font-bold uppercase tracking-[0.3em] text-slate-400">
                Màn hình
              </p>
            </div>

            {/* Seat Rows */}
            <div className="overflow-x-auto pb-2">
              <div className="mx-auto flex min-w-[560px] max-w-3xl flex-col gap-2.5">
                {rows.map(({ row, seats: rowSeats }) => (
                  <div key={row} className="flex items-center justify-center gap-2">
                    <span className="w-6 text-center text-xs font-bold text-slate-500">{row}</span>
                    <div className="flex flex-1 items-center justify-center gap-1.5 sm:gap-2">
                      {rowSeats.map((seat) => {
                        const isSelected = selectedCodes.includes(seat.code);
                        const isConflict = conflictCodes.includes(seat.code);
                        const isCouple = seat.type === 'COUPLE';
                        const isVip = seat.type === 'VIP';

                        let seatClasses = '';
                        if (seat.status === 'SOLD') {
                          seatClasses =
                            'cursor-not-allowed border-slate-800 bg-slate-800/70 text-slate-600 line-through';
                        } else if (seat.status === 'HELD') {
                          seatClasses =
                            'cursor-not-allowed border-amber-700/40 bg-amber-900/30 text-amber-500/70';
                        } else if (isSelected) {
                          seatClasses =
                            'border-cinema-accent bg-cinema-accent text-white shadow-lg shadow-cinema-accent/40 scale-105';
                        } else if (isCouple) {
                          seatClasses =
                            'border-pink-500/50 bg-pink-500/15 text-pink-200 hover:border-pink-400 hover:bg-pink-500/30';
                        } else if (isVip) {
                          seatClasses =
                            'border-amber-500/50 bg-amber-500/15 text-amber-200 hover:border-amber-400 hover:bg-amber-500/30';
                        } else {
                          seatClasses =
                            'border-slate-600/70 bg-cinema-elevated text-slate-200 hover:border-cinema-accent hover:bg-cinema-accent/20';
                        }

                        if (isConflict) {
                          seatClasses += ' ring-2 ring-red-500 ring-offset-2 ring-offset-cinema-surface animate-pulse';
                        }

                        return (
                          <button
                            key={seat.code}
                            type="button"
                            disabled={seat.status !== 'AVAILABLE'}
                            onClick={() => toggleSeat(seat)}
                            title={`${seat.code} (${seat.type}) — ${formatVnd(seat.price)}`}
                            className={`flex h-9 items-center justify-center rounded-lg border text-[11px] font-bold transition ${
                              isCouple ? 'w-16 sm:w-20' : 'w-9 sm:w-10'
                            } ${seatClasses}`}
                          >
                            {seat.code}
                          </button>
                        );
                      })}
                    </div>
                    <span className="w-6 text-center text-xs font-bold text-slate-500">{row}</span>
                  </div>
                ))}
              </div>
            </div>

            {/* Legend */}
            <div className="mt-8 flex flex-wrap items-center justify-center gap-x-5 gap-y-2.5 border-t border-cinema-border/70 pt-6 text-xs text-slate-300">
              <div className="flex items-center gap-2">
                <span className="h-4 w-4 rounded border border-slate-600 bg-cinema-elevated" />
                <span>Thường (Trống)</span>
              </div>
              <div className="flex items-center gap-2">
                <span className="h-4 w-4 rounded border border-amber-500/60 bg-amber-500/20" />
                <span>VIP</span>
              </div>
              <div className="flex items-center gap-2">
                <span className="h-4 w-7 rounded border border-pink-500/60 bg-pink-500/20" />
                <span>Ghế đôi (Couple)</span>
              </div>
              <div className="flex items-center gap-2">
                <span className="h-4 w-4 rounded border border-cinema-accent bg-cinema-accent" />
                <span>Đang chọn</span>
              </div>
              <div className="flex items-center gap-2">
                <span className="h-4 w-4 rounded border border-amber-700/50 bg-amber-900/40" />
                <span>Đang được giữ</span>
              </div>
              <div className="flex items-center gap-2">
                <span className="h-4 w-4 rounded border border-slate-800 bg-slate-800" />
                <span>Đã bán</span>
              </div>
            </div>
          </div>

          {/* Summary Sidebar */}
          <aside className="flex flex-col rounded-3xl border border-cinema-border bg-cinema-surface p-6 lg:sticky lg:top-24 lg:self-start">
            <h2 className="text-lg font-bold text-white">{showtime.movieTitle}</h2>
            <div className="mt-3 space-y-2 text-xs text-slate-300">
              <p className="flex items-center gap-2">
                <MapPin className="h-4 w-4 text-cinema-accent" />
                <span>
                  {showtime.cinemaName} — <strong>{showtime.hallName}</strong>
                </span>
              </p>
              <p className="flex items-center gap-2">
                <Clock className="h-4 w-4 text-cinema-accent" />
                <span>{formatDateTime(showtime.startTime)}</span>
              </p>
            </div>

            <div className="my-5 border-t border-cinema-border/70" />

            <div className="flex-1">
              <div className="flex items-center justify-between text-xs text-slate-400">
                <span>Ghế đã chọn ({selectedSeatObjects.length})</span>
                {selectedSeatObjects.length > 0 && (
                  <button
                    type="button"
                    onClick={() => setSelectedCodes([])}
                    className="text-rose-400 hover:underline"
                  >
                    Bỏ chọn
                  </button>
                )}
              </div>

              {selectedSeatObjects.length === 0 ? (
                <p className="mt-3 rounded-xl border border-dashed border-cinema-border p-4 text-center text-xs text-slate-500">
                  Nhấn vào các ghế trống trên sơ đồ để chọn ghế
                </p>
              ) : (
                <ul className="mt-3 space-y-2">
                  {selectedSeatObjects.map((seat) => (
                    <li
                      key={seat.code}
                      className="flex items-center justify-between rounded-xl bg-cinema-elevated px-3 py-2 text-sm"
                    >
                      <div className="flex items-center gap-2">
                        <span className="rounded-md bg-cinema-accent/20 px-2 py-0.5 text-xs font-bold text-rose-300">
                          {seat.code}
                        </span>
                        <span className="text-xs text-slate-400">{seat.type}</span>
                      </div>
                      <span className="font-semibold text-white">{formatVnd(seat.price)}</span>
                    </li>
                  ))}
                </ul>
              )}
            </div>

            <div className="mt-6 border-t border-cinema-border/70 pt-4">
              <div className="flex items-center justify-between">
                <span className="text-sm text-slate-400">Tổng tạm tính</span>
                <span className="text-xl font-extrabold text-amber-400">
                  {formatVnd(totalAmount)}
                </span>
              </div>

              {seatsQuery.data?.holdTtlSeconds && (
                <p className="mt-1.5 text-[11px] text-slate-500">
                  Thời gian giữ ghế: {Math.floor(seatsQuery.data.holdTtlSeconds / 60)} phút sau khi
                  xác nhận.
                </p>
              )}

              <button
                type="button"
                disabled={selectedCodes.length === 0 || submitting}
                onClick={handleHoldSeats}
                className="mt-5 flex w-full items-center justify-center gap-2 rounded-2xl bg-cinema-accent py-3.5 text-sm font-bold text-white shadow-lg shadow-cinema-accent/30 transition hover:bg-cinema-accentHover disabled:cursor-not-allowed disabled:opacity-40"
              >
                {submitting ? (
                  <>
                    <Spinner size="sm" />
                    Đang giữ ghế...
                  </>
                ) : isAuthenticated ? (
                  <>
                    <Ticket className="h-4 w-4" />
                    Giữ ghế
                  </>
                ) : (
                  <>
                    <LogIn className="h-4 w-4" />
                    Đăng nhập để giữ ghế
                  </>
                )}
              </button>
            </div>
          </aside>
        </div>
      )}
    </div>
  );
};
