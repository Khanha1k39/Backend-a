import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { ChevronLeft, ChevronRight, Flame, Search, Sparkles, X } from 'lucide-react';
import { fetchGenres, fetchMovies, searchMovies } from '../api/endpoints';
import { extractPageMeta, MovieStatus } from '../api/types';
import { MovieCard } from '../components/MovieCard';
import { Spinner } from '../components/Spinner';

export const HomePage: React.FC = () => {
  const [status, setStatus] = useState<MovieStatus>('NOW_SHOWING');
  const [selectedGenre, setSelectedGenre] = useState<string>('');
  const [page, setPage] = useState(0);
  const [searchInput, setSearchInput] = useState('');
  const [debouncedQuery, setDebouncedQuery] = useState('');

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedQuery(searchInput.trim());
    }, 300);
    return () => window.clearTimeout(timer);
  }, [searchInput]);

  const isSearching = debouncedQuery.length > 0;

  const genresQuery = useQuery({
    queryKey: ['genres'],
    queryFn: fetchGenres,
    staleTime: 5 * 60 * 1000,
  });

  const moviesQuery = useQuery({
    queryKey: ['movies', status, selectedGenre, page],
    queryFn: () =>
      fetchMovies({
        status,
        genre: selectedGenre || undefined,
        page,
        size: 12,
      }),
    enabled: !isSearching,
  });

  const searchQuery = useQuery({
    queryKey: ['movies-search', debouncedQuery],
    queryFn: () => searchMovies(debouncedQuery),
    enabled: isSearching,
  });

  const movies = isSearching ? (searchQuery.data ?? []) : (moviesQuery.data?.content ?? []);
  const pageMeta = extractPageMeta(moviesQuery.data);
  const isLoading = isSearching ? searchQuery.isLoading : moviesQuery.isLoading;
  const featured = !isSearching && status === 'NOW_SHOWING' && page === 0 && !selectedGenre
    ? movies[0]
    : undefined;

  const handleTabChange = (next: MovieStatus) => {
    setStatus(next);
    setPage(0);
  };

  const handleGenreChange = (genre: string) => {
    setSelectedGenre((prev) => (prev === genre ? '' : genre));
    setPage(0);
  };

  return (
    <div className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
      {/* Hero Banner */}
      <section className="relative mb-10 overflow-hidden rounded-3xl border border-cinema-border/80 bg-gradient-to-br from-[#19101c] via-cinema-surface to-[#0c1425] p-6 sm:p-10">
        <div className="pointer-events-none absolute -right-24 -top-24 h-72 w-72 rounded-full bg-cinema-accent/15 blur-3xl" />
        <div className="pointer-events-none absolute -bottom-24 left-1/3 h-64 w-64 rounded-full bg-amber-500/10 blur-3xl" />

        <div className="relative z-10 flex flex-col gap-6 lg:flex-row lg:items-end lg:justify-between">
          <div className="max-w-2xl">
            <div className="inline-flex items-center gap-2 rounded-full border border-cinema-accent/30 bg-cinema-accent/10 px-3 py-1 text-xs font-semibold text-rose-300">
              <Sparkles className="h-3.5 w-3.5" />
              Đặt vé tức thì • Chọn ghế thời gian thực
            </div>
            <h1 className="mt-4 text-3xl font-extrabold tracking-tight text-white sm:text-4xl lg:text-5xl">
              Trải nghiệm điện ảnh <span className="text-cinema-accent">đỉnh cao</span>
            </h1>
            <p className="mt-3 text-sm leading-relaxed text-slate-300 sm:text-base">
              Khám phá các bộ phim bom tấn đang chiếu, chọn ghế trực quan theo thời gian thực và
              nhận vé QR điện tử ngay sau khi thanh toán.
            </p>
            {featured && (
              <div className="mt-5 flex flex-wrap items-center gap-3">
                <Link
                  to={`/movies/${featured.id}`}
                  className="inline-flex items-center gap-2 rounded-xl bg-cinema-accent px-5 py-2.5 text-sm font-semibold text-white shadow-lg shadow-cinema-accent/30 transition hover:bg-cinema-accentHover"
                >
                  <Flame className="h-4 w-4" />
                  Đặt vé: {featured.title}
                </Link>
              </div>
            )}
          </div>

          {/* Search box */}
          <div className="w-full lg:w-96">
            <label htmlFor="movie-search" className="sr-only">
              Tìm kiếm phim
            </label>
            <div className="relative">
              <Search className="pointer-events-none absolute left-4 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
              <input
                id="movie-search"
                type="text"
                value={searchInput}
                onChange={(e) => setSearchInput(e.target.value)}
                placeholder="Tìm tên phim, đạo diễn, diễn viên..."
                className="w-full rounded-2xl border border-cinema-border bg-cinema-bg/90 py-3 pl-11 pr-10 text-sm text-white placeholder-slate-500 outline-none transition focus:border-cinema-accent focus:ring-2 focus:ring-cinema-accent/30"
              />
              {searchInput && (
                <button
                  type="button"
                  onClick={() => {
                    setSearchInput('');
                    setDebouncedQuery('');
                  }}
                  className="absolute right-3 top-1/2 -translate-y-1/2 rounded-lg p-1 text-slate-400 hover:bg-white/10 hover:text-white"
                  aria-label="Xóa tìm kiếm"
                >
                  <X className="h-4 w-4" />
                </button>
              )}
            </div>
          </div>
        </div>
      </section>

      {/* Tabs & Genre Filters */}
      {!isSearching ? (
        <div className="mb-8 flex flex-col gap-4">
          <div className="flex flex-wrap items-center justify-between gap-4">
            <div className="inline-flex rounded-2xl border border-cinema-border bg-cinema-surface p-1">
              <button
                type="button"
                onClick={() => handleTabChange('NOW_SHOWING')}
                className={`rounded-xl px-5 py-2 text-sm font-semibold transition ${
                  status === 'NOW_SHOWING'
                    ? 'bg-cinema-accent text-white shadow'
                    : 'text-slate-400 hover:text-white'
                }`}
              >
                Đang chiếu
              </button>
              <button
                type="button"
                onClick={() => handleTabChange('COMING_SOON')}
                className={`rounded-xl px-5 py-2 text-sm font-semibold transition ${
                  status === 'COMING_SOON'
                    ? 'bg-cinema-accent text-white shadow'
                    : 'text-slate-400 hover:text-white'
                }`}
              >
                Sắp chiếu
              </button>
            </div>

            {pageMeta.totalElements > 0 && (
              <p className="text-xs text-slate-400">
                Hiển thị <span className="font-semibold text-slate-200">{movies.length}</span> /{' '}
                {pageMeta.totalElements} phim
              </p>
            )}
          </div>

          {genresQuery.data && genresQuery.data.length > 0 && (
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={() => {
                  setSelectedGenre('');
                  setPage(0);
                }}
                className={`rounded-full border px-3.5 py-1.5 text-xs font-medium transition ${
                  selectedGenre === ''
                    ? 'border-cinema-accent bg-cinema-accent/15 text-rose-300'
                    : 'border-cinema-border bg-cinema-surface text-slate-300 hover:border-slate-500'
                }`}
              >
                Tất cả thể loại
              </button>
              {genresQuery.data.map((genre) => (
                <button
                  key={genre}
                  type="button"
                  onClick={() => handleGenreChange(genre)}
                  className={`rounded-full border px-3.5 py-1.5 text-xs font-medium transition ${
                    selectedGenre === genre
                      ? 'border-cinema-accent bg-cinema-accent/15 text-rose-300'
                      : 'border-cinema-border bg-cinema-surface text-slate-300 hover:border-slate-500'
                  }`}
                >
                  {genre}
                </button>
              ))}
            </div>
          )}
        </div>
      ) : (
        <div className="mb-6 flex items-center justify-between rounded-2xl border border-cinema-border bg-cinema-surface px-4 py-3">
          <p className="text-sm text-slate-300">
            Kết quả tìm kiếm cho{' '}
            <span className="font-semibold text-white">“{debouncedQuery}”</span> (
            {movies.length} phim)
          </p>
          <button
            type="button"
            onClick={() => {
              setSearchInput('');
              setDebouncedQuery('');
            }}
            className="text-xs font-semibold text-cinema-accent hover:underline"
          >
            Xóa bộ lọc
          </button>
        </div>
      )}

      {/* Movie Grid */}
      {isLoading ? (
        <div className="flex min-h-[320px] flex-col items-center justify-center gap-3">
          <Spinner size="lg" />
          <p className="text-sm text-slate-400">Đang tải danh sách phim...</p>
        </div>
      ) : movies.length === 0 ? (
        <div className="flex min-h-[280px] flex-col items-center justify-center rounded-3xl border border-dashed border-cinema-border bg-cinema-surface/50 p-10 text-center">
          <p className="text-base font-semibold text-slate-200">Không tìm thấy phim phù hợp</p>
          <p className="mt-1 text-sm text-slate-400">
            Thử chọn thể loại khác hoặc thay đổi từ khóa tìm kiếm.
          </p>
        </div>
      ) : (
        <div className="grid grid-cols-2 gap-4 sm:grid-cols-3 md:gap-6 lg:grid-cols-4">
          {movies.map((movie) => (
            <MovieCard key={movie.id} movie={movie} />
          ))}
        </div>
      )}

      {/* Pagination */}
      {!isSearching && pageMeta.totalPages > 1 && (
        <div className="mt-10 flex items-center justify-center gap-3">
          <button
            type="button"
            disabled={page <= 0}
            onClick={() => setPage((p) => Math.max(0, p - 1))}
            className="inline-flex items-center gap-1 rounded-xl border border-cinema-border bg-cinema-surface px-3.5 py-2 text-sm font-medium text-slate-200 transition hover:border-slate-500 disabled:cursor-not-allowed disabled:opacity-40"
          >
            <ChevronLeft className="h-4 w-4" />
            Trước
          </button>
          <span className="text-sm text-slate-400">
            Trang <strong className="text-white">{pageMeta.number + 1}</strong> /{' '}
            {pageMeta.totalPages}
          </span>
          <button
            type="button"
            disabled={page + 1 >= pageMeta.totalPages}
            onClick={() => setPage((p) => p + 1)}
            className="inline-flex items-center gap-1 rounded-xl border border-cinema-border bg-cinema-surface px-3.5 py-2 text-sm font-medium text-slate-200 transition hover:border-slate-500 disabled:cursor-not-allowed disabled:opacity-40"
          >
            Sau
            <ChevronRight className="h-4 w-4" />
          </button>
        </div>
      )}
    </div>
  );
};
