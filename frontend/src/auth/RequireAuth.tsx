import React, { useEffect } from 'react';
import { Link } from 'react-router-dom';
import { ShieldAlert } from 'lucide-react';
import { AppRole, useAuth } from './AuthContext';
import { Spinner } from '../components/Spinner';

interface RequireAuthProps {
  children: React.ReactNode;
  roles?: AppRole[];
}

export const RequireAuth: React.FC<RequireAuthProps> = ({ children, roles }) => {
  const { isReady, isAuthenticated, hasRole, login } = useAuth();

  useEffect(() => {
    if (isReady && !isAuthenticated) {
      login(window.location.href);
    }
  }, [isReady, isAuthenticated, login]);

  if (!isReady || !isAuthenticated) {
    return (
      <div className="flex min-h-[60vh] flex-col items-center justify-center gap-4 text-slate-300">
        <Spinner size="lg" />
        <p className="text-sm">Đang chuyển hướng đến trang đăng nhập...</p>
      </div>
    );
  }

  if (roles && roles.length > 0 && !hasRole(roles)) {
    return (
      <div className="mx-auto my-16 max-w-md rounded-2xl border border-red-500/30 bg-cinema-surface p-8 text-center">
        <ShieldAlert className="mx-auto h-12 w-12 text-red-400" />
        <h1 className="mt-4 text-xl font-bold text-white">Không có quyền truy cập</h1>
        <p className="mt-2 text-sm text-slate-400">
          Tài khoản của bạn không có quyền ({roles.join(' / ')}) để truy cập trang này.
        </p>
        <Link
          to="/"
          className="mt-6 inline-flex items-center justify-center rounded-xl bg-cinema-accent px-5 py-2.5 text-sm font-semibold text-white transition hover:bg-cinema-accentHover"
        >
          Về trang chủ
        </Link>
      </div>
    );
  }

  return <>{children}</>;
};
