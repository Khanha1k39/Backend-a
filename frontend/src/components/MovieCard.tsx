import React from 'react';
import { Link } from 'react-router-dom';
import { Clock, Star } from 'lucide-react';
import { MovieDto } from '../api/types';
import { MoviePoster } from './MoviePoster';

interface MovieCardProps {
  movie: MovieDto;
}

export const MovieCard: React.FC<MovieCardProps> = ({ movie }) => {
  return (
    <Link
      to={`/movies/${movie.id}`}
      className="group flex flex-col overflow-hidden rounded-2xl border border-cinema-border/80 bg-cinema-surface shadow-card transition duration-300 hover:-translate-y-1 hover:border-cinema-accent/60"
    >
      <div className="relative aspect-[2/3] w-full overflow-hidden bg-cinema-elevated">
        <MoviePoster
          src={movie.posterUrl}
          title={movie.title}
          id={movie.id}
          className="h-full w-full transition duration-500 group-hover:scale-105"
        />
        <div className="pointer-events-none absolute inset-0 bg-gradient-to-t from-cinema-bg via-transparent to-black/30 opacity-80" />

        <div className="absolute left-3 top-3 flex items-center gap-1.5">
          {movie.ageRating && (
            <span className="rounded-md bg-cinema-accent px-2 py-0.5 text-[11px] font-bold tracking-wide text-white shadow">
              {movie.ageRating}
            </span>
          )}
          {movie.status === 'COMING_SOON' && (
            <span className="rounded-md bg-sky-500/90 px-2 py-0.5 text-[11px] font-semibold text-white shadow">
              Sắp chiếu
            </span>
          )}
        </div>

        {typeof movie.rating === 'number' && movie.rating > 0 && (
          <div className="absolute right-3 top-3 flex items-center gap-1 rounded-lg bg-black/70 px-2 py-1 text-xs font-bold text-amber-400 backdrop-blur-sm">
            <Star className="h-3.5 w-3.5 fill-amber-400 text-amber-400" />
            <span>{movie.rating.toFixed(1)}</span>
          </div>
        )}

        <div className="absolute bottom-3 left-3 right-3 flex items-center justify-between text-xs text-slate-300">
          <span className="inline-flex items-center gap-1 rounded-md bg-black/60 px-2 py-0.5 backdrop-blur-sm">
            <Clock className="h-3 w-3 text-slate-400" />
            {movie.durationMinutes} phút
          </span>
        </div>
      </div>

      <div className="flex flex-1 flex-col p-4">
        <h3 className="line-clamp-2 text-base font-bold text-white transition group-hover:text-cinema-accent">
          {movie.title}
        </h3>
        {movie.genres && movie.genres.length > 0 && (
          <p className="mt-1.5 line-clamp-1 text-xs text-slate-400">{movie.genres.join(' • ')}</p>
        )}
        <div className="mt-auto pt-4">
          <span className="inline-flex w-full items-center justify-center rounded-xl bg-cinema-elevated py-2 text-xs font-semibold text-slate-200 transition group-hover:bg-cinema-accent group-hover:text-white">
            {movie.status === 'NOW_SHOWING' ? 'Đặt vé ngay' : 'Xem chi tiết'}
          </span>
        </div>
      </div>
    </Link>
  );
};
