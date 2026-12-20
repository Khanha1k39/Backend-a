import { apiRequest } from './client';
import {
  BookingDto,
  BookingStatsDto,
  CheckoutRequest,
  CinemaDto,
  CreateBookingRequest,
  CreateMovieRequest,
  CreateShowtimeRequest,
  HallDto,
  MovieDto,
  MovieStatus,
  PagedResponse,
  PaymentDto,
  QueueJoinResponse,
  QueueStatusResponse,
  ShowtimeDto,
  ShowtimeSeatsResponse,
} from './types';

// ---- Movies ----
export function fetchMovies(params: {
  status?: MovieStatus;
  genre?: string;
  page?: number;
  size?: number;
}): Promise<PagedResponse<MovieDto>> {
  const qs = new URLSearchParams();
  if (params.status) qs.set('status', params.status);
  if (params.genre) qs.set('genre', params.genre);
  qs.set('page', String(params.page ?? 0));
  qs.set('size', String(params.size ?? 12));
  return apiRequest<PagedResponse<MovieDto>>(`/api/movies?${qs.toString()}`);
}

export function fetchMovieById(id: number): Promise<MovieDto> {
  return apiRequest<MovieDto>(`/api/movies/${id}`);
}

export function searchMovies(q: string): Promise<MovieDto[]> {
  const qs = new URLSearchParams({ q });
  return apiRequest<MovieDto[]>(`/api/movies/search?${qs.toString()}`);
}

export function fetchGenres(): Promise<string[]> {
  return apiRequest<string[]>('/api/movies/genres');
}

export function createMovie(payload: CreateMovieRequest): Promise<MovieDto> {
  return apiRequest<MovieDto>('/api/movies', {
    method: 'POST',
    body: payload,
  });
}

// ---- Cinemas & Showtimes ----
export function fetchCinemas(): Promise<CinemaDto[]> {
  return apiRequest<CinemaDto[]>('/api/cinemas');
}

export function fetchCinemaHalls(cinemaId: number): Promise<HallDto[]> {
  return apiRequest<HallDto[]>(`/api/cinemas/${cinemaId}/halls`);
}

export function fetchShowtimes(params: {
  movieId?: number;
  cinemaId?: number;
  date?: string;
}): Promise<ShowtimeDto[]> {
  const qs = new URLSearchParams();
  if (params.movieId !== undefined) qs.set('movieId', String(params.movieId));
  if (params.cinemaId !== undefined) qs.set('cinemaId', String(params.cinemaId));
  if (params.date) qs.set('date', params.date);
  return apiRequest<ShowtimeDto[]>(`/api/showtimes?${qs.toString()}`);
}

export function createShowtime(payload: CreateShowtimeRequest): Promise<ShowtimeDto> {
  return apiRequest<ShowtimeDto>('/api/showtimes', {
    method: 'POST',
    body: payload,
  });
}

// ---- Bookings & Virtual Queue ----
export function fetchShowtimeSeats(showtimeId: number): Promise<ShowtimeSeatsResponse> {
  return apiRequest<ShowtimeSeatsResponse>(`/api/bookings/showtimes/${showtimeId}/seats`);
}

export function createBooking(
  payload: CreateBookingRequest,
  idempotencyKey: string,
  queueToken?: string
): Promise<BookingDto> {
  const headers: Record<string, string> = {
    'Idempotency-Key': idempotencyKey,
  };
  if (queueToken) {
    headers['X-Queue-Token'] = queueToken;
  }
  return apiRequest<BookingDto>('/api/bookings', {
    method: 'POST',
    headers,
    body: payload,
    silentError: true, // Page handles 409 conflicts with seat highlights & explicit banner
  });
}

export function fetchMyBookings(): Promise<BookingDto[]> {
  return apiRequest<BookingDto[]>('/api/bookings/me');
}

export function fetchBookingById(bookingId: string, silentError = false): Promise<BookingDto> {
  return apiRequest<BookingDto>(`/api/bookings/${bookingId}`, { silentError });
}

export function cancelBooking(bookingId: string): Promise<BookingDto | void> {
  return apiRequest<BookingDto | void>(`/api/bookings/${bookingId}/cancel`, {
    method: 'POST',
  });
}

export function fetchAllBookings(page = 0, size = 20): Promise<PagedResponse<BookingDto>> {
  return apiRequest<PagedResponse<BookingDto>>(`/api/bookings?page=${page}&size=${size}`);
}

export function fetchBookingStats(): Promise<BookingStatsDto> {
  return apiRequest<BookingStatsDto>('/api/bookings/stats');
}

export function joinShowtimeQueue(showtimeId: number): Promise<QueueJoinResponse> {
  return apiRequest<QueueJoinResponse>(`/api/bookings/queue/${showtimeId}/join`, {
    method: 'POST',
  });
}

export function fetchQueueStatus(showtimeId: number, token: string): Promise<QueueStatusResponse> {
  const qs = new URLSearchParams({ token });
  return apiRequest<QueueStatusResponse>(`/api/bookings/queue/${showtimeId}/status?${qs.toString()}`, {
    silentError: true,
  });
}

export function checkInTicket(ticketCode: string): Promise<BookingDto> {
  return apiRequest<BookingDto>(`/api/bookings/tickets/${encodeURIComponent(ticketCode)}/check-in`, {
    method: 'POST',
    silentError: true,
  });
}

// ---- Payments ----
export function fetchPaymentByBooking(bookingId: string): Promise<PaymentDto> {
  return apiRequest<PaymentDto>(`/api/payments/booking/${bookingId}`, { silentError: true });
}

export function checkoutBookingPayment(
  bookingId: string,
  payload: CheckoutRequest,
  idempotencyKey: string
): Promise<PaymentDto> {
  return apiRequest<PaymentDto>(`/api/payments/booking/${bookingId}/checkout`, {
    method: 'POST',
    headers: {
      'Idempotency-Key': idempotencyKey,
    },
    body: payload,
  });
}
