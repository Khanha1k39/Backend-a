import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { AlertCircle, CheckCircle2, Info, X } from 'lucide-react';

export type ToastVariant = 'error' | 'success' | 'warning' | 'info';

export interface ToastInput {
  title: string;
  message?: string;
  meta?: string;
  variant?: ToastVariant;
  durationMs?: number;
}

interface ToastItem extends ToastInput {
  id: string;
  variant: ToastVariant;
}

interface ToastContextValue {
  addToast: (toast: ToastInput) => void;
  removeToast: (id: string) => void;
}

const ToastContext = createContext<ToastContextValue | null>(null);

type ExternalToastListener = (toast: ToastInput) => void;
const listeners = new Set<ExternalToastListener>();

/** Allows non-React modules (such as the API client) to emit RFC 7807 error toasts. */
export function emitToast(toast: ToastInput): void {
  listeners.forEach((listener) => listener(toast));
}

export const ToastProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [toasts, setToasts] = useState<ToastItem[]>([]);

  const removeToast = useCallback((id: string) => {
    setToasts((prev) => prev.filter((t) => t.id !== id));
  }, []);

  const addToast = useCallback(
    (input: ToastInput) => {
      const id = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
      const item: ToastItem = {
        ...input,
        id,
        variant: input.variant ?? 'info',
      };
      setToasts((prev) => [...prev.slice(-4), item]);
      const duration = input.durationMs ?? (item.variant === 'error' ? 6000 : 4000);
      window.setTimeout(() => removeToast(id), duration);
    },
    [removeToast]
  );

  useEffect(() => {
    listeners.add(addToast);
    return () => {
      listeners.delete(addToast);
    };
  }, [addToast]);

  return (
    <ToastContext.Provider value={{ addToast, removeToast }}>
      {children}
      <div
        aria-live="polite"
        className="pointer-events-none fixed bottom-4 right-4 z-50 flex w-full max-w-sm flex-col gap-2.5 px-4 sm:px-0"
      >
        {toasts.map((toast) => {
          const styles =
            toast.variant === 'error'
              ? 'border-red-500/40 bg-[#1c1016]/95 text-red-100'
              : toast.variant === 'success'
                ? 'border-emerald-500/40 bg-[#0d1c17]/95 text-emerald-100'
                : toast.variant === 'warning'
                  ? 'border-amber-500/40 bg-[#1d170c]/95 text-amber-100'
                  : 'border-sky-500/40 bg-[#0e1726]/95 text-sky-100';

          const Icon =
            toast.variant === 'success'
              ? CheckCircle2
              : toast.variant === 'info'
                ? Info
                : AlertCircle;

          const iconColor =
            toast.variant === 'error'
              ? 'text-red-400'
              : toast.variant === 'success'
                ? 'text-emerald-400'
                : toast.variant === 'warning'
                  ? 'text-amber-400'
                  : 'text-sky-400';

          return (
            <div
              key={toast.id}
              className={`pointer-events-auto flex items-start gap-3 rounded-xl border p-4 shadow-2xl backdrop-blur-md transition-all ${styles}`}
            >
              <Icon className={`mt-0.5 h-5 w-5 shrink-0 ${iconColor}`} />
              <div className="min-w-0 flex-1">
                <p className="text-sm font-semibold">{toast.title}</p>
                {toast.message && (
                  <p className="mt-1 break-words text-xs opacity-90">{toast.message}</p>
                )}
                {toast.meta && (
                  <p className="mt-1.5 font-mono text-[10px] opacity-60">{toast.meta}</p>
                )}
              </div>
              <button
                type="button"
                onClick={() => removeToast(toast.id)}
                className="rounded-lg p-1 opacity-70 transition hover:bg-white/10 hover:opacity-100"
                aria-label="Đóng thông báo"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
          );
        })}
      </div>
    </ToastContext.Provider>
  );
};

export function useToast(): ToastContextValue {
  const ctx = useContext(ToastContext);
  if (!ctx) {
    throw new Error('useToast must be used within ToastProvider');
  }
  return ctx;
}
