import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  BarChart3,
  CalendarPlus,
  ChevronLeft,
  ChevronRight,
  DollarSign,
  Film,
  Flame,
  ListChecks,
  PlusCircle,
  Ticket,
} from 'lucide-react';
import {
  createMovie,
  createShowtime,
  fetchAllBookings,
  fetchBookingStats,
  fetchCinemaHalls,
  fetchCinemas,
  fetchMovies,
} from '../api/endpoints';
import { BookingStatus, extractPageMeta, MovieStatus } from '../api/types';
import { Spinner } from '../components/Spinner';
import { StatusBadge } from '../components/StatusBadge';
import { useToast } from '../components/ToastContext';
import { formatDateTime, formatVnd } from '../utils/format';

type AdminTab = 'STATS' | 'CREATE_MOVIE' | 'CREATE_SHOWTIME' | 'BOOKINGS';

export const AdminPage: React.FC = () => {
  const [tab, setTab] = useState<AdminTab>('STATS');
  const [bookingsPage, setBookingsPage] = useState(0);
  const queryClient = useQueryClient();
  const { addToast } = useToast();

  // ---- Stats ----
  const statsQuery = useQuery({
    queryKey: ['admin-stats'],
    queryFn: fetchBookingStats,
    enabled: tab === 'STATS',
  });

  // ---- Bookings list ----
  const bookingsQuery = useQuery({
    queryKey: ['admin-bookings', bookingsPage],
    queryFn: () => fetchAllBookings(bookingsPage, 20),
    enabled: tab === 'BOOKINGS',
  });

  // ---- Data for Create Showtime ----
  const moviesForFormQuery = useQuery({
    queryKey: ['admin-movies-select'],
    queryFn: () => fetchMovies({ page: 0, size: 100 }),
    enabled: tab === 'CREATE_SHOWTIME',
  });

  const cinemasQuery = useQuery({
    queryKey: ['cinemas'],
    queryFn: fetchCinemas,
    enabled: tab === 'CREATE_SHOWTIME',
  });

  // ---- Create Movie Form State ----
  const [movieForm, setMovieForm] = useState({
    title: '',
    description: '',
    durationMinutes: '120',
    genres: 'Hành động, Phiêu lưu',
    director: '',
    cast: '',
    releaseDate: new Date().toISOString().slice(0, 10),
    posterUrl: '',
    trailerUrl: '',
    rating: '8.0',
    ageRating: 'T13',
    status: 'NOW_SHOWING' as MovieStatus,
  });

  const createMovieMutation = useMutation({
    mutationFn: createMovie,
    onSuccess: (created) => {
      addToast({
        variant: 'success',
        title: 'Tạo phim thành công',
        message: `Đã thêm phim "${created.title}" (#${created.id}).`,
      });
      queryClient.invalidateQueries({ queryKey: ['movies'] });
      queryClient.invalidateQueries({ queryKey: ['admin-movies-select'] });
      queryClient.invalidateQueries({ queryKey: ['genres'] });
      setMovieForm((f) => ({
        ...f,
        title: '',
        description: '',
        director: '',
        cast: '',
        posterUrl: '',
        trailerUrl: '',
      }));
    },
  });

  // ---- Create Showtime Form State ----
  const [selectedCinemaId, setSelectedCinemaId] = useState<string>('');
  const [showtimeForm, setShowtimeForm] = useState({
    movieId: '',
    hallId: '',
    startTime: '',
    basePrice: '90000',
    hot: false,
  });

  const hallsQuery = useQuery({
    queryKey: ['cinema-halls', selectedCinemaId],
    queryFn: () => fetchCinemaHalls(Number(selectedCinemaId)),
    enabled: Boolean(selectedCinemaId),
  });

  const createShowtimeMutation = useMutation({
    mutationFn: createShowtime,
    onSuccess: (created) => {
      addToast({
        variant: 'success',
        title: 'Tạo suất chiếu thành công',
        message: `${created.movieTitle} tại ${created.cinemaName} (${created.hallName}) lúc ${formatDateTime(created.startTime)}.`,
      });
      queryClient.invalidateQueries({ queryKey: ['showtimes'] });
      setShowtimeForm((f) => ({ ...f, startTime: '', hot: false }));
    },
  });

  const handleMovieSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const genres = movieForm.genres
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);
    const cast = movieForm.cast
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);

    createMovieMutation.mutate({
      title: movieForm.title.trim(),
      description: movieForm.description.trim(),
      durationMinutes: Number(movieForm.durationMinutes) || 120,
      genres,
      director: movieForm.director.trim(),
      cast,
      releaseDate: movieForm.releaseDate,
      posterUrl: movieForm.posterUrl.trim() || undefined,
      trailerUrl: movieForm.trailerUrl.trim() || undefined,
      rating: movieForm.rating ? Number(movieForm.rating) : undefined,
      ageRating: movieForm.ageRating || undefined,
      status: movieForm.status,
    });
  };

  const handleShowtimeSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!showtimeForm.movieId || !showtimeForm.hallId || !showtimeForm.startTime) {
      addToast({
        variant: 'warning',
        title: 'Thiếu thông tin',
        message: 'Vui lòng chọn phim, phòng chiếu và thời gian bắt đầu.',
      });
      return;
    }
    const isoStart = new Date(showtimeForm.startTime).toISOString();
    createShowtimeMutation.mutate({
      movieId: Number(showtimeForm.movieId),
      hallId: Number(showtimeForm.hallId),
      startTime: isoStart,
      basePrice: Number(showtimeForm.basePrice) || 90000,
      hot: showtimeForm.hot,
    });
  };

  // Normalize flexible stats response structure
  const normalizedStats = useMemo(() => {
    const raw = statsQuery.data;
    if (!raw) return null;
    const countsObj =
      (raw.countsByStatus ?? raw.byStatus ?? raw.statusCounts ?? {}) as Record<string, number>;
    const entries = Object.entries(countsObj).map(([k, v]) => [k, Number(v) || 0] as const);
    const sumCounts = entries.reduce((acc, [, v]) => acc + v, 0);
    const totalBookings = typeof raw.totalBookings === 'number' ? raw.totalBookings : sumCounts;
    const revenue =
      typeof raw.totalRevenue === 'number'
        ? raw.totalRevenue
        : typeof raw.revenue === 'number'
          ? raw.revenue
          : 0;
    return { totalBookings, revenue, entries };
  }, [statsQuery.data]);

  const bookingsMeta = extractPageMeta(bookingsQuery.data);
  const inputClass =
    'w-full rounded-xl border border-cinema-border bg-cinema-bg px-3.5 py-2.5 text-sm text-white placeholder-slate-500 outline-none transition focus:border-cinema-accent focus:ring-2 focus:ring-cinema-accent/25';

  return (
    <div className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
      <div className="mb-8 flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-extrabold text-white sm:text-3xl">Bảng điều khiển Quản trị</h1>
          <p className="mt-1 text-sm text-slate-400">
            Thống kê doanh thu, quản lý phim, lịch chiếu và đơn đặt vé
          </p>
        </div>

        <div className="inline-flex flex-wrap gap-1.5 rounded-2xl border border-cinema-border bg-cinema-surface p-1">
          {(
            [
              ['STATS', 'Thống kê', BarChart3],
              ['CREATE_MOVIE', 'Tạo phim', Film],
              ['CREATE_SHOWTIME', 'Tạo suất chiếu', CalendarPlus],
              ['BOOKINGS', 'Đơn đặt vé', ListChecks],
            ] as const
          ).map(([key, label, Icon]) => (
            <button
              key={key}
              type="button"
              onClick={() => setTab(key)}
              className={`inline-flex items-center gap-1.5 rounded-xl px-4 py-2 text-xs font-semibold transition ${
                tab === key
                  ? 'bg-cinema-accent text-white shadow'
                  : 'text-slate-400 hover:text-white'
              }`}
            >
              <Icon className="h-4 w-4" />
              {label}
            </button>
          ))}
        </div>
      </div>

      {/* TAB 1: STATS */}
      {tab === 'STATS' && (
        <div>
          {statsQuery.isLoading ? (
            <div className="flex min-h-[260px] items-center justify-center">
              <Spinner size="lg" />
            </div>
          ) : normalizedStats ? (
            <div className="space-y-6">
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
                <div className="rounded-3xl border border-cinema-border bg-cinema-surface p-6">
                  <div className="flex items-center justify-between">
                    <span className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                      Tổng doanh thu
                    </span>
                    <DollarSign className="h-5 w-5 text-amber-400" />
                  </div>
                  <p className="mt-3 text-3xl font-extrabold text-amber-400">
                    {formatVnd(normalizedStats.revenue)}
                  </p>
                </div>

                <div className="rounded-3xl border border-cinema-border bg-cinema-surface p-6">
                  <div className="flex items-center justify-between">
                    <span className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                      Tổng số đơn đặt vé
                    </span>
                    <Ticket className="h-5 w-5 text-cinema-accent" />
                  </div>
                  <p className="mt-3 text-3xl font-extrabold text-white">
                    {normalizedStats.totalBookings}
                  </p>
                </div>

                <div className="rounded-3xl border border-cinema-border bg-cinema-surface p-6">
                  <div className="flex items-center justify-between">
                    <span className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                      Đã xác nhận / Check-in
                    </span>
                    <BarChart3 className="h-5 w-5 text-emerald-400" />
                  </div>
                  <p className="mt-3 text-3xl font-extrabold text-emerald-400">
                    {normalizedStats.entries
                      .filter(([k]) => k === 'CONFIRMED' || k === 'CHECKED_IN')
                      .reduce((s, [, v]) => s + v, 0)}
                  </p>
                </div>
              </div>

              <div className="rounded-3xl border border-cinema-border bg-cinema-surface p-6">
                <h2 className="text-base font-bold text-white">Phân bổ theo trạng thái</h2>
                {normalizedStats.entries.length === 0 ? (
                  <p className="mt-4 text-sm text-slate-400">Chưa có dữ liệu đơn đặt vé.</p>
                ) : (
                  <div className="mt-5 grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-5">
                    {normalizedStats.entries.map(([statusKey, count]) => {
                      const pct =
                        normalizedStats.totalBookings > 0
                          ? Math.round((count / normalizedStats.totalBookings) * 100)
                          : 0;
                      return (
                        <div
                          key={statusKey}
                          className="rounded-2xl border border-cinema-border bg-cinema-elevated p-4"
                        >
                          <StatusBadge status={statusKey as BookingStatus} />
                          <p className="mt-3 text-2xl font-extrabold text-white">{count}</p>
                          <div className="mt-2 h-1.5 w-full overflow-hidden rounded-full bg-cinema-bg">
                            <div
                              className="h-full rounded-full bg-cinema-accent"
                              style={{ width: `${pct}%` }}
                            />
                          </div>
                          <p className="mt-1 text-[11px] text-slate-400">{pct}% tổng số đơn</p>
                        </div>
                      );
                    })}
                  </div>
                )}
              </div>
            </div>
          ) : (
            <p className="text-sm text-slate-400">Không có dữ liệu thống kê.</p>
          )}
        </div>
      )}

      {/* TAB 2: CREATE MOVIE */}
      {tab === 'CREATE_MOVIE' && (
        <form
          onSubmit={handleMovieSubmit}
          className="mx-auto max-w-3xl rounded-3xl border border-cinema-border bg-cinema-surface p-6 sm:p-8"
        >
          <div className="mb-6 flex items-center gap-2.5">
            <PlusCircle className="h-5 w-5 text-cinema-accent" />
            <h2 className="text-lg font-bold text-white">Thêm phim mới</h2>
          </div>

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <div className="sm:col-span-2">
              <label className="mb-1.5 block text-xs font-medium text-slate-300">Tên phim *</label>
              <input
                required
                className={inputClass}
                value={movieForm.title}
                onChange={(e) => setMovieForm({ ...movieForm, title: e.target.value })}
                placeholder="VD: Dune: Hành Tinh Cát - Phần 2"
              />
            </div>

            <div className="sm:col-span-2">
              <label className="mb-1.5 block text-xs font-medium text-slate-300">Mô tả *</label>
              <textarea
                required
                rows={3}
                className={inputClass}
                value={movieForm.description}
                onChange={(e) => setMovieForm({ ...movieForm, description: e.target.value })}
                placeholder="Tóm tắt nội dung bộ phim..."
              />
            </div>

            <div>
              <label className="mb-1.5 block text-xs font-medium text-slate-300">
                Thời lượng (phút) *
              </label>
              <input
                required
                type="number"
                min={30}
                max={400}
                className={inputClass}
                value={movieForm.durationMinutes}
                onChange={(e) => setMovieForm({ ...movieForm, durationMinutes: e.target.value })}
              />
            </div>

            <div>
              <label className="mb-1.5 block text-xs font-medium text-slate-300">
                Ngày khởi chiếu *
              </label>
              <input
                required
                type="date"
                className={inputClass}
                value={movieForm.releaseDate}
                onChange={(e) => setMovieForm({ ...movieForm, releaseDate: e.target.value })}
              />
            </div>

            <div>
              <label className="mb-1.5 block text-xs font-medium text-slate-300">
                Thể loại (phân cách bằng dấu phẩy) *
              </label>
              <input
                required
                className={inputClass}
                value={movieForm.genres}
                onChange={(e) => setMovieForm({ ...movieForm, genres: e.target.value })}
                placeholder="Hành động, Khoa học viễn tưởng"
              />
            </div>

            <div>
              <label className="mb-1.5 block text-xs font-medium text-slate-300">Đạo diễn *</label>
              <input
                required
                className={inputClass}
                value={movieForm.director}
                onChange={(e) => setMovieForm({ ...movieForm, director: e.target.value })}
                placeholder="Denis Villeneuve"
              />
            </div>

            <div className="sm:col-span-2">
              <label className="mb-1.5 block text-xs font-medium text-slate-300">
                Diễn viên (phân cách bằng dấu phẩy)
              </label>
              <input
                className={inputClass}
                value={movieForm.cast}
                onChange={(e) => setMovieForm({ ...movieForm, cast: e.target.value })}
                placeholder="Timothée Chalamet, Zendaya"
              />
            </div>

            <div>
              <label className="mb-1.5 block text-xs font-medium text-slate-300">Poster URL</label>
              <input
                type="url"
                className={inputClass}
                value={movieForm.posterUrl}
                onChange={(e) => setMovieForm({ ...movieForm, posterUrl: e.target.value })}
                placeholder="https://picsum.photos/seed/movie11/400/600"
              />
            </div>

            <div>
              <label className="mb-1.5 block text-xs font-medium text-slate-300">Trailer URL</label>
              <input
                type="url"
                className={inputClass}
                value={movieForm.trailerUrl}
                onChange={(e) => setMovieForm({ ...movieForm, trailerUrl: e.target.value })}
                placeholder="https://youtube.com/watch?v=..."
              />
            </div>

            <div>
              <label className="mb-1.5 block text-xs font-medium text-slate-300">
                Điểm đánh giá (0 - 10)
              </label>
              <input
                type="number"
                step="0.1"
                min={0}
                max={10}
                className={inputClass}
                value={movieForm.rating}
                onChange={(e) => setMovieForm({ ...movieForm, rating: e.target.value })}
              />
            </div>

            <div>
              <label className="mb-1.5 block text-xs font-medium text-slate-300">Phân loại tuổi</label>
              <select
                className={inputClass}
                value={movieForm.ageRating}
                onChange={(e) => setMovieForm({ ...movieForm, ageRating: e.target.value })}
              >
                <option value="P">P - Mọi lứa tuổi</option>
                <option value="K">K - Dưới 13 tuổi có người lớn</option>
                <option value="T13">T13 - Từ 13 tuổi</option>
                <option value="T16">T16 - Từ 16 tuổi</option>
                <option value="T18">T18 - Từ 18 tuổi</option>
              </select>
            </div>

            <div className="sm:col-span-2">
              <label className="mb-1.5 block text-xs font-medium text-slate-300">Trạng thái *</label>
              <select
                className={inputClass}
                value={movieForm.status}
                onChange={(e) =>
                  setMovieForm({ ...movieForm, status: e.target.value as MovieStatus })
                }
              >
                <option value="NOW_SHOWING">Đang chiếu (NOW_SHOWING)</option>
                <option value="COMING_SOON">Sắp chiếu (COMING_SOON)</option>
              </select>
            </div>
          </div>

          <button
            type="submit"
            disabled={createMovieMutation.isPending}
            className="mt-6 inline-flex items-center gap-2 rounded-xl bg-cinema-accent px-6 py-3 text-sm font-bold text-white shadow-lg shadow-cinema-accent/25 transition hover:bg-cinema-accentHover disabled:opacity-50"
          >
            {createMovieMutation.isPending ? <Spinner size="sm" /> : <PlusCircle className="h-4 w-4" />}
            Tạo phim
          </button>
        </form>
      )}

      {/* TAB 3: CREATE SHOWTIME */}
      {tab === 'CREATE_SHOWTIME' && (
        <form
          onSubmit={handleShowtimeSubmit}
          className="mx-auto max-w-2xl rounded-3xl border border-cinema-border bg-cinema-surface p-6 sm:p-8"
        >
          <div className="mb-6 flex items-center gap-2.5">
            <CalendarPlus className="h-5 w-5 text-cinema-accent" />
            <h2 className="text-lg font-bold text-white">Tạo suất chiếu mới</h2>
          </div>

          <div className="space-y-4">
            <div>
              <label className="mb-1.5 block text-xs font-medium text-slate-300">Chọn phim *</label>
              <select
                required
                className={inputClass}
                value={showtimeForm.movieId}
                onChange={(e) => setShowtimeForm({ ...showtimeForm, movieId: e.target.value })}
              >
                <option value="">-- Chọn bộ phim --</option>
                {(moviesForFormQuery.data?.content ?? []).map((m) => (
                  <option key={m.id} value={m.id}>
                    #{m.id} — {m.title} ({m.durationMinutes} phút)
                  </option>
                ))}
              </select>
            </div>

            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <div>
                <label className="mb-1.5 block text-xs font-medium text-slate-300">Chọn rạp *</label>
                <select
                  required
                  className={inputClass}
                  value={selectedCinemaId}
                  onChange={(e) => {
                    setSelectedCinemaId(e.target.value);
                    setShowtimeForm((f) => ({ ...f, hallId: '' }));
                  }}
                >
                  <option value="">-- Chọn rạp --</option>
                  {(cinemasQuery.data ?? []).map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.name} ({c.city})
                    </option>
                  ))}
                </select>
              </div>

              <div>
                <label className="mb-1.5 block text-xs font-medium text-slate-300">
                  Chọn phòng chiếu *
                </label>
                <select
                  required
                  disabled={!selectedCinemaId || hallsQuery.isLoading}
                  className={inputClass}
                  value={showtimeForm.hallId}
                  onChange={(e) => setShowtimeForm({ ...showtimeForm, hallId: e.target.value })}
                >
                  <option value="">
                    {!selectedCinemaId
                      ? '-- Chọn rạp trước --'
                      : hallsQuery.isLoading
                        ? 'Đang tải phòng...'
                        : '-- Chọn phòng chiếu --'}
                  </option>
                  {(hallsQuery.data ?? []).map((h) => (
                    <option key={h.id} value={h.id}>
                      {h.name} ({h.seatCount} ghế)
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <div>
                <label className="mb-1.5 block text-xs font-medium text-slate-300">
                  Thời gian bắt đầu *
                </label>
                <input
                  required
                  type="datetime-local"
                  className={inputClass}
                  value={showtimeForm.startTime}
                  onChange={(e) => setShowtimeForm({ ...showtimeForm, startTime: e.target.value })}
                />
              </div>

              <div>
                <label className="mb-1.5 block text-xs font-medium text-slate-300">
                  Giá vé cơ bản (VND) *
                </label>
                <input
                  required
                  type="number"
                  min={10000}
                  step={5000}
                  className={inputClass}
                  value={showtimeForm.basePrice}
                  onChange={(e) => setShowtimeForm({ ...showtimeForm, basePrice: e.target.value })}
                />
              </div>
            </div>

            <label className="flex cursor-pointer items-center gap-3 rounded-2xl border border-amber-500/30 bg-amber-500/5 p-4">
              <input
                type="checkbox"
                checked={showtimeForm.hot}
                onChange={(e) => setShowtimeForm({ ...showtimeForm, hot: e.target.checked })}
                className="h-4 w-4 rounded accent-amber-500"
              />
              <div>
                <span className="inline-flex items-center gap-1 text-sm font-semibold text-amber-300">
                  <Flame className="h-4 w-4" />
                  Đánh dấu là suất chiếu Hot
                </span>
                <p className="text-xs text-slate-400">
                  Kích hoạt phòng chờ ảo (Virtual Waiting Room) để kiểm soát lưu lượng đặt vé.
                </p>
              </div>
            </label>
          </div>

          <button
            type="submit"
            disabled={createShowtimeMutation.isPending}
            className="mt-6 inline-flex items-center gap-2 rounded-xl bg-cinema-accent px-6 py-3 text-sm font-bold text-white shadow-lg shadow-cinema-accent/25 transition hover:bg-cinema-accentHover disabled:opacity-50"
          >
            {createShowtimeMutation.isPending ? (
              <Spinner size="sm" />
            ) : (
              <CalendarPlus className="h-4 w-4" />
            )}
            Tạo suất chiếu
          </button>
        </form>
      )}

      {/* TAB 4: BOOKINGS TABLE */}
      {tab === 'BOOKINGS' && (
        <div className="overflow-hidden rounded-3xl border border-cinema-border bg-cinema-surface">
          {bookingsQuery.isLoading ? (
            <div className="flex min-h-[260px] items-center justify-center">
              <Spinner size="lg" />
            </div>
          ) : (
            <>
              <div className="overflow-x-auto">
                <table className="w-full text-left text-sm">
                  <thead className="border-b border-cinema-border bg-cinema-elevated/80 text-xs uppercase tracking-wider text-slate-400">
                    <tr>
                      <th className="px-4 py-3.5">Mã vé / Đơn</th>
                      <th className="px-4 py-3.5">Phim & Rạp</th>
                      <th className="px-4 py-3.5">Ghế</th>
                      <th className="px-4 py-3.5">Tổng tiền</th>
                      <th className="px-4 py-3.5">Trạng thái</th>
                      <th className="px-4 py-3.5">Thời gian tạo</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-cinema-border/60">
                    {(bookingsQuery.data?.content ?? []).length === 0 ? (
                      <tr>
                        <td colSpan={6} className="px-4 py-10 text-center text-slate-400">
                          Chưa có đơn đặt vé nào.
                        </td>
                      </tr>
                    ) : (
                      (bookingsQuery.data?.content ?? []).map((b) => (
                        <tr key={b.id} className="hover:bg-white/[0.02]">
                          <td className="px-4 py-3.5">
                            <p className="font-mono text-xs font-bold text-white">
                              {b.ticketCode || b.id.slice(0, 8)}
                            </p>
                            <p className="font-mono text-[10px] text-slate-500">
                              User: {b.userId.slice(0, 12)}
                            </p>
                          </td>
                          <td className="px-4 py-3.5">
                            <p className="font-semibold text-white">{b.movieTitle}</p>
                            <p className="text-xs text-slate-400">
                              {b.cinemaName} • {b.hallName} • {formatDateTime(b.startTime)}
                            </p>
                          </td>
                          <td className="px-4 py-3.5 font-mono text-xs text-slate-200">
                            {b.seats.map((s) => s.code).join(', ')}
                          </td>
                          <td className="px-4 py-3.5 font-semibold text-amber-400">
                            {formatVnd(b.totalAmount)}
                          </td>
                          <td className="px-4 py-3.5">
                            <StatusBadge status={b.status} />
                          </td>
                          <td className="px-4 py-3.5 text-xs text-slate-400">
                            {formatDateTime(b.createdAt)}
                          </td>
                        </tr>
                      ))
                    )}
                  </tbody>
                </table>
              </div>

              {bookingsMeta.totalPages > 1 && (
                <div className="flex items-center justify-between border-t border-cinema-border px-4 py-3">
                  <span className="text-xs text-slate-400">
                    Trang {bookingsMeta.number + 1} / {bookingsMeta.totalPages} ({bookingsMeta.totalElements} đơn)
                  </span>
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      disabled={bookingsPage <= 0}
                      onClick={() => setBookingsPage((p) => Math.max(0, p - 1))}
                      className="inline-flex items-center gap-1 rounded-lg border border-cinema-border px-3 py-1.5 text-xs text-slate-200 disabled:opacity-40"
                    >
                      <ChevronLeft className="h-3.5 w-3.5" />
                      Trước
                    </button>
                    <button
                      type="button"
                      disabled={bookingsPage + 1 >= bookingsMeta.totalPages}
                      onClick={() => setBookingsPage((p) => p + 1)}
                      className="inline-flex items-center gap-1 rounded-lg border border-cinema-border px-3 py-1.5 text-xs text-slate-200 disabled:opacity-40"
                    >
                      Sau
                      <ChevronRight className="h-3.5 w-3.5" />
                    </button>
                  </div>
                </div>
              )}
            </>
          )}
        </div>
      )}
    </div>
  );
};
