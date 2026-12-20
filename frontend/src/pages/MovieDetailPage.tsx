import React, { useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  ArrowLeft,
  Calendar,
  Clock,
  ExternalLink,
  Flame,
  MapPin,
  Star,
  UserCheck,
  Users,
} from 'lucide-react';
import { fetchMovieById, fetchShowtimes } from '../api/endpoints';
import { ShowtimeDto } from '../api/types';
import { MoviePoster } from '../components/MoviePoster';
import { Spinner } from '../components/Spinner';
import { formatDate, formatTime, formatVnd, getNextSevenDays } from '../utils/format';

export const MovieDetailPage: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const movieId = Number(id);
  const days = useMemo(() => getNextSevenDays(), []);
  const [selectedDate, setSelectedDate] = useState(days[0].dateStr);

  const movieQuery = useQuery({
    queryKey: ['movie', movieId],
    queryFn: () => fetchMovieById(movieId),
    enabled: Number.isFinite(movieId) && movieId > 0,
  });

  const showtimesQuery = useQuery({
    queryKey: ['showtimes', movieId, selectedDate],
    queryFn: () => fetchShowtimes({ movieId, date: selectedDate }),
    enabled: Number.isFinite(movieId) && movieId > 0,
  });

  const groupedByCinema = useMemo(() => {
    const map = new Map<string, { cinemaId: number; cinemaName: string; items: ShowtimeDto[] }>();
    const list = [...(showtimesQuery.data ?? [])].sort(
      (a, b) => new Date(a.startTime).getTime() - new Date(b.startTime).getTime()
    );
    for (const st of list) {
      const key = `${st.cinemaId}-${st.cinemaName}`;
      if (!map.has(key)) {
        map.set(key, { cinemaId: st.cinemaId, cinemaName: st.cinemaName, items: [] });
      }
      map.get(key)!.items.push(st);
    }
    return Array.from(map.values());
  }, [showtimesQuery.data]);

  if (movieQuery.isLoading) {
    return (
      <div className="flex min-h-[60vh] flex-col items-center justify-center gap-3">
        <Spinner size="lg" />
        <p className="text-sm text-slate-400">Đang tải thông tin phim...</p>
      </div>
    );
  }

  const movie = movieQuery.data;
  if (!movie) {
    return (
      <div className="mx-auto max-w-3xl px-4 py-16 text-center">
        <p className="text-lg font-semibold text-white">Không tìm thấy bộ phim này.</p>
        <Link to="/" className="mt-4 inline-block text-sm text-cinema-accent hover:underline">
          ← Quay lại danh sách phim
        </Link>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
      <Link
        to="/"
        className="mb-6 inline-flex items-center gap-2 text-sm font-medium text-slate-400 transition hover:text-white"
      >
        <ArrowLeft className="h-4 w-4" />
        Quay lại trang chủ
      </Link>

      {/* Movie Overview */}
      <section className="overflow-hidden rounded-3xl border border-cinema-border bg-cinema-surface p-6 shadow-card sm:p-8">
        <div className="grid grid-cols-1 gap-8 md:grid-cols-[260px_1fr]">
          <div className="mx-auto w-full max-w-[260px] overflow-hidden rounded-2xl border border-cinema-border bg-cinema-elevated shadow-2xl">
            <MoviePoster
              src={movie.posterUrl}
              title={movie.title}
              id={movie.id}
              className="aspect-[2/3] w-full"
            />
          </div>

          <div className="flex flex-col">
            <div className="flex flex-wrap items-center gap-2">
              {movie.ageRating && (
                <span className="rounded-md bg-cinema-accent px-2.5 py-0.5 text-xs font-bold text-white">
                  {movie.ageRating}
                </span>
              )}
              <span className="rounded-md border border-cinema-border bg-cinema-elevated px-2.5 py-0.5 text-xs font-medium text-slate-300">
                {movie.status === 'NOW_SHOWING' ? 'Đang chiếu' : 'Sắp chiếu'}
              </span>
              {typeof movie.rating === 'number' && movie.rating > 0 && (
                <span className="inline-flex items-center gap-1 rounded-md bg-amber-500/15 px-2.5 py-0.5 text-xs font-bold text-amber-400">
                  <Star className="h-3.5 w-3.5 fill-amber-400" />
                  {movie.rating.toFixed(1)} / 10
                </span>
              )}
            </div>

            <h1 className="mt-3 text-2xl font-extrabold text-white sm:text-4xl">{movie.title}</h1>

            <div className="mt-4 flex flex-wrap gap-2">
              {(movie.genres ?? []).map((g) => (
                <span
                  key={g}
                  className="rounded-full border border-cinema-border bg-cinema-bg px-3 py-1 text-xs font-medium text-slate-300"
                >
                  {g}
                </span>
              ))}
            </div>

            <p className="mt-5 leading-relaxed text-slate-300">{movie.description}</p>

            <div className="mt-6 grid grid-cols-1 gap-3 border-t border-cinema-border/70 pt-5 text-sm sm:grid-cols-2">
              <div className="flex items-center gap-2.5 text-slate-300">
                <Clock className="h-4 w-4 text-cinema-accent" />
                <span className="text-slate-400">Thời lượng:</span>
                <strong className="text-white">{movie.durationMinutes} phút</strong>
              </div>
              <div className="flex items-center gap-2.5 text-slate-300">
                <Calendar className="h-4 w-4 text-cinema-accent" />
                <span className="text-slate-400">Khởi chiếu:</span>
                <strong className="text-white">{formatDate(movie.releaseDate)}</strong>
              </div>
              {movie.director && (
                <div className="flex items-center gap-2.5 text-slate-300">
                  <UserCheck className="h-4 w-4 text-cinema-accent" />
                  <span className="text-slate-400">Đạo diễn:</span>
                  <strong className="text-white">{movie.director}</strong>
                </div>
              )}
              {movie.cast && movie.cast.length > 0 && (
                <div className="flex items-start gap-2.5 text-slate-300 sm:col-span-2">
                  <Users className="mt-0.5 h-4 w-4 shrink-0 text-cinema-accent" />
                  <div>
                    <span className="text-slate-400">Diễn viên: </span>
                    <span className="text-slate-200">{movie.cast.join(', ')}</span>
                  </div>
                </div>
              )}
            </div>

            {movie.trailerUrl && (
              <div className="mt-6">
                <a
                  href={movie.trailerUrl}
                  target="_blank"
                  rel="noreferrer"
                  className="inline-flex items-center gap-2 rounded-xl border border-cinema-border bg-cinema-elevated px-4 py-2 text-sm font-semibold text-slate-200 transition hover:border-cinema-accent hover:text-white"
                >
                  Xem Trailer
                  <ExternalLink className="h-4 w-4" />
                </a>
              </div>
            )}
          </div>
        </div>
      </section>

      {/* Showtimes Picker */}
      <section className="mt-10">
        <div className="flex flex-col justify-between gap-2 sm:flex-row sm:items-end">
          <div>
            <h2 className="text-2xl font-bold text-white">Lịch chiếu</h2>
            <p className="text-sm text-slate-400">Chọn ngày và suất chiếu phù hợp để chọn ghế</p>
          </div>
        </div>

        {/* Next 7 days picker */}
        <div className="mt-5 grid grid-cols-7 gap-2 overflow-x-auto pb-1">
          {days.map((day) => {
            const active = selectedDate === day.dateStr;
            return (
              <button
                key={day.dateStr}
                type="button"
                onClick={() => setSelectedDate(day.dateStr)}
                className={`flex min-w-[78px] flex-col items-center rounded-2xl border px-3 py-3 text-center transition ${
                  active
                    ? 'border-cinema-accent bg-cinema-accent text-white shadow-lg shadow-cinema-accent/25'
                    : 'border-cinema-border bg-cinema-surface text-slate-300 hover:border-slate-500'
                }`}
              >
                <span className={`text-[11px] font-medium ${active ? 'text-rose-100' : 'text-slate-400'}`}>
                  {day.label}
                </span>
                <span className="mt-1 text-xl font-extrabold leading-none">{day.dayNum}</span>
                <span className={`mt-1 text-[11px] ${active ? 'text-rose-100' : 'text-slate-500'}`}>
                  {day.monthLabel}
                </span>
              </button>
            );
          })}
        </div>

        {/* Grouped by Cinema */}
        <div className="mt-6 space-y-4">
          {showtimesQuery.isLoading ? (
            <div className="flex items-center justify-center rounded-2xl border border-cinema-border bg-cinema-surface py-14">
              <Spinner />
            </div>
          ) : groupedByCinema.length === 0 ? (
            <div className="rounded-2xl border border-dashed border-cinema-border bg-cinema-surface/50 px-6 py-12 text-center">
              <p className="font-semibold text-slate-200">
                Chưa có suất chiếu cho ngày {formatDate(selectedDate)}
              </p>
              <p className="mt-1 text-sm text-slate-400">Vui lòng thử chọn ngày khác.</p>
            </div>
          ) : (
            groupedByCinema.map((group) => (
              <div
                key={group.cinemaId}
                className="rounded-2xl border border-cinema-border bg-cinema-surface p-5 sm:p-6"
              >
                <div className="flex items-center gap-2.5 border-b border-cinema-border/70 pb-4">
                  <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-cinema-accent/15 text-cinema-accent">
                    <MapPin className="h-4 w-4" />
                  </div>
                  <div>
                    <h3 className="text-base font-bold text-white">{group.cinemaName}</h3>
                    <p className="text-xs text-slate-400">{group.items.length} suất chiếu</p>
                  </div>
                </div>

                <div className="mt-4 flex flex-wrap gap-3">
                  {group.items.map((st) => (
                    <Link
                      key={st.id}
                      to={`/showtimes/${st.id}/seats`}
                      className={`group relative flex min-w-[148px] flex-col rounded-2xl border p-3.5 transition ${
                        st.hot
                          ? 'border-amber-500/50 bg-gradient-to-br from-amber-500/10 to-cinema-elevated hover:border-amber-400'
                          : 'border-cinema-border bg-cinema-elevated hover:border-cinema-accent'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-lg font-extrabold text-white transition group-hover:text-cinema-accent">
                          {formatTime(st.startTime)}
                        </span>
                        {st.hot && (
                          <span className="inline-flex items-center gap-0.5 rounded-full bg-amber-500/20 px-2 py-0.5 text-[11px] font-bold text-amber-300">
                            <Flame className="h-3 w-3 text-amber-400" />
                            Hot
                          </span>
                        )}
                      </div>
                      <span className="mt-1 text-xs text-slate-400">{st.hallName}</span>
                      <span className="mt-2 text-xs font-semibold text-slate-200">
                        Từ {formatVnd(st.basePrice)}
                      </span>
                    </Link>
                  ))}
                </div>
              </div>
            ))
          )}
        </div>
      </section>
    </div>
  );
};
