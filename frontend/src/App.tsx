import React from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { AuthProvider } from './auth/AuthContext';
import { RequireAuth } from './auth/RequireAuth';
import { Header } from './components/Header';
import { ToastProvider } from './components/ToastContext';
import { AdminPage } from './pages/AdminPage';
import { CheckoutPage } from './pages/CheckoutPage';
import { HomePage } from './pages/HomePage';
import { MovieDetailPage } from './pages/MovieDetailPage';
import { MyTicketsPage } from './pages/MyTicketsPage';
import { SeatSelectionPage } from './pages/SeatSelectionPage';
import { StaffCheckInPage } from './pages/StaffCheckInPage';

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
});

export const App: React.FC = () => {
  return (
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <AuthProvider>
          <BrowserRouter>
            <div className="flex min-h-screen flex-col bg-cinema-bg text-slate-100">
              <Header />
              <main className="flex-1">
                <Routes>
                  <Route path="/" element={<HomePage />} />
                  <Route path="/movies/:id" element={<MovieDetailPage />} />
                  <Route path="/showtimes/:id/seats" element={<SeatSelectionPage />} />
                  <Route
                    path="/checkout/:bookingId"
                    element={
                      <RequireAuth>
                        <CheckoutPage />
                      </RequireAuth>
                    }
                  />
                  <Route
                    path="/my-tickets"
                    element={
                      <RequireAuth>
                        <MyTicketsPage />
                      </RequireAuth>
                    }
                  />
                  <Route
                    path="/staff/check-in"
                    element={
                      <RequireAuth roles={['STAFF', 'ADMIN']}>
                        <StaffCheckInPage />
                      </RequireAuth>
                    }
                  />
                  <Route
                    path="/admin"
                    element={
                      <RequireAuth roles={['ADMIN']}>
                        <AdminPage />
                      </RequireAuth>
                    }
                  />
                  <Route path="*" element={<Navigate to="/" replace />} />
                </Routes>
              </main>
              <footer className="border-t border-cinema-border/60 bg-cinema-surface/40 py-6 text-center text-xs text-slate-500">
                <div className="mx-auto max-w-7xl px-4">
                  CineBook — Hệ thống đặt vé xem phim trực tuyến • Microservices Demo
                </div>
              </footer>
            </div>
          </BrowserRouter>
        </AuthProvider>
      </ToastProvider>
    </QueryClientProvider>
  );
};

export default App;
