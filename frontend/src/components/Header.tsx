import React, { useState } from 'react';
import { Link, NavLink } from 'react-router-dom';
import {
  Clapperboard,
  LogIn,
  LogOut,
  Menu,
  QrCode,
  ShieldCheck,
  Ticket,
  User,
  X,
} from 'lucide-react';
import { useAuth } from '../auth/AuthContext';

export const Header: React.FC = () => {
  const { isAuthenticated, user, hasRole, login, logout } = useAuth();
  const [mobileOpen, setMobileOpen] = useState(false);

  const isStaffOrAdmin = hasRole(['STAFF', 'ADMIN']);
  const isAdmin = hasRole('ADMIN');

  const navLinkClass = ({ isActive }: { isActive: boolean }) =>
    `flex items-center gap-2 rounded-xl px-3.5 py-2 text-sm font-medium transition ${
      isActive
        ? 'bg-cinema-accent/15 text-cinema-accent'
        : 'text-slate-300 hover:bg-white/5 hover:text-white'
    }`;

  const primaryRole = isAdmin ? 'ADMIN' : hasRole('STAFF') ? 'STAFF' : 'USER';

  return (
    <header className="sticky top-0 z-40 border-b border-cinema-border/70 bg-cinema-bg/85 backdrop-blur-xl">
      <div className="mx-auto flex h-16 max-w-7xl items-center justify-between px-4 sm:px-6 lg:px-8">
        <div className="flex items-center gap-8">
          <Link to="/" className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-gradient-to-br from-cinema-accent to-rose-700 shadow-lg shadow-cinema-accent/30">
              <Clapperboard className="h-5 w-5 text-white" />
            </div>
            <div className="leading-tight">
              <span className="text-lg font-extrabold tracking-tight text-white">
                Cine<span className="text-cinema-accent">Book</span>
              </span>
            </div>
          </Link>

          <nav className="hidden items-center gap-1 md:flex">
            <NavLink to="/" end className={navLinkClass}>
              Phim
            </NavLink>
            {isAuthenticated && (
              <NavLink to="/my-tickets" className={navLinkClass}>
                <Ticket className="h-4 w-4" />
                Vé của tôi
              </NavLink>
            )}
            {isStaffOrAdmin && (
              <NavLink to="/staff/check-in" className={navLinkClass}>
                <QrCode className="h-4 w-4" />
                Check-in
              </NavLink>
            )}
            {isAdmin && (
              <NavLink to="/admin" className={navLinkClass}>
                <ShieldCheck className="h-4 w-4" />
                Quản trị
              </NavLink>
            )}
          </nav>
        </div>

        <div className="hidden items-center gap-3 md:flex">
          {isAuthenticated && user ? (
            <>
              <div className="flex items-center gap-2.5 rounded-xl border border-cinema-border bg-cinema-surface px-3 py-1.5">
                <div className="flex h-7 w-7 items-center justify-center rounded-full bg-cinema-accent/20 text-cinema-accent">
                  <User className="h-4 w-4" />
                </div>
                <div className="text-left leading-tight">
                  <p className="text-xs font-semibold text-white">{user.username}</p>
                  <p className="text-[10px] font-medium uppercase tracking-wider text-amber-400">
                    {primaryRole}
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={logout}
                className="inline-flex items-center gap-1.5 rounded-xl border border-cinema-border px-3.5 py-2 text-sm font-medium text-slate-300 transition hover:border-rose-500/40 hover:bg-rose-500/10 hover:text-rose-300"
              >
                <LogOut className="h-4 w-4" />
                Đăng xuất
              </button>
            </>
          ) : (
            <button
              type="button"
              onClick={() => login()}
              className="inline-flex items-center gap-2 rounded-xl bg-cinema-accent px-4 py-2 text-sm font-semibold text-white shadow-lg shadow-cinema-accent/25 transition hover:bg-cinema-accentHover"
            >
              <LogIn className="h-4 w-4" />
              Đăng nhập
            </button>
          )}
        </div>

        <button
          type="button"
          onClick={() => setMobileOpen((v) => !v)}
          className="inline-flex items-center justify-center rounded-xl border border-cinema-border p-2 text-slate-300 md:hidden"
          aria-label="Mở menu"
        >
          {mobileOpen ? <X className="h-5 w-5" /> : <Menu className="h-5 w-5" />}
        </button>
      </div>

      {mobileOpen && (
        <div className="border-t border-cinema-border bg-cinema-surface px-4 pb-4 pt-3 md:hidden">
          <div className="flex flex-col gap-1">
            <NavLink to="/" end className={navLinkClass} onClick={() => setMobileOpen(false)}>
              Phim
            </NavLink>
            {isAuthenticated && (
              <NavLink
                to="/my-tickets"
                className={navLinkClass}
                onClick={() => setMobileOpen(false)}
              >
                <Ticket className="h-4 w-4" />
                Vé của tôi
              </NavLink>
            )}
            {isStaffOrAdmin && (
              <NavLink
                to="/staff/check-in"
                className={navLinkClass}
                onClick={() => setMobileOpen(false)}
              >
                <QrCode className="h-4 w-4" />
                Check-in
              </NavLink>
            )}
            {isAdmin && (
              <NavLink to="/admin" className={navLinkClass} onClick={() => setMobileOpen(false)}>
                <ShieldCheck className="h-4 w-4" />
                Quản trị
              </NavLink>
            )}
          </div>
          <div className="mt-3 border-t border-cinema-border pt-3">
            {isAuthenticated && user ? (
              <div className="flex items-center justify-between">
                <div>
                  <p className="text-sm font-semibold text-white">{user.username}</p>
                  <p className="text-xs text-amber-400">{primaryRole}</p>
                </div>
                <button
                  type="button"
                  onClick={() => {
                    setMobileOpen(false);
                    logout();
                  }}
                  className="inline-flex items-center gap-1.5 rounded-xl border border-rose-500/40 bg-rose-500/10 px-3 py-1.5 text-xs font-semibold text-rose-300"
                >
                  <LogOut className="h-3.5 w-3.5" />
                  Đăng xuất
                </button>
              </div>
            ) : (
              <button
                type="button"
                onClick={() => {
                  setMobileOpen(false);
                  login();
                }}
                className="flex w-full items-center justify-center gap-2 rounded-xl bg-cinema-accent py-2.5 text-sm font-semibold text-white"
              >
                <LogIn className="h-4 w-4" />
                Đăng nhập
              </button>
            )}
          </div>
        </div>
      )}
    </header>
  );
};
