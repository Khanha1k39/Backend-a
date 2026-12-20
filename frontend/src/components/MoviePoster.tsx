import React, { useState } from 'react';
import { Film } from 'lucide-react';

interface MoviePosterProps {
  src?: string | null;
  title: string;
  id?: number;
  className?: string;
}

const FALLBACK_GRADIENTS = [
  'from-rose-950 via-slate-900 to-indigo-950',
  'from-amber-950 via-stone-900 to-rose-950',
  'from-indigo-950 via-slate-900 to-cyan-950',
  'from-purple-950 via-slate-900 to-fuchsia-950',
  'from-emerald-950 via-slate-900 to-teal-950',
];

export const MoviePoster: React.FC<MoviePosterProps> = ({ src, title, id = 0, className = '' }) => {
  const [failed, setFailed] = useState(false);

  const gradient = FALLBACK_GRADIENTS[Math.abs(id || title.length) % FALLBACK_GRADIENTS.length];

  if (!src || failed) {
    return (
      <div
        className={`flex flex-col items-center justify-center bg-gradient-to-br ${gradient} p-5 text-center ${className}`}
      >
        <div className="mb-3 flex h-12 w-12 items-center justify-center rounded-2xl border border-white/10 bg-white/5">
          <Film className="h-6 w-6 text-cinema-accent" />
        </div>
        <span className="line-clamp-3 text-sm font-bold tracking-wide text-slate-100">{title}</span>
      </div>
    );
  }

  return (
    <img
      src={src}
      alt={title}
      loading="lazy"
      onError={() => setFailed(true)}
      className={`object-cover ${className}`}
    />
  );
};
