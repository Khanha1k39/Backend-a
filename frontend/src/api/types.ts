export type MovieStatus = 'NOW_SHOWING' | 'COMING_SOON';

export interface MovieDto {
  id: number;
  title: string;
  description: string;
  durationMinutes: number;
  genres: string[];
  director: string;
  cast: string[];
  releaseDate: string;
  posterUrl?: string | null;
  trailerUrl?: string | null;
  rating?: number | null;
  ageRating?: string | null;
  status: MovieStatus;
}

export interface CreateMovieRequest {
  title: string;
  description: string;
  durationMinutes: number;
  genres: string[];
  director: string;
  cast: string[];
  releaseDate: string;
  posterUrl?: string;
  trailerUrl?: string;
  rating?: number;
  ageRating?: string;
  status: MovieStatus;
}

export interface PageMeta {
  size: number;
  number: number;
  totalElements: number;
  totalPages: number;
}

/**
 * Supports both Spring Data 3.3+ PagedModel ({ content, page: {...} })
 * and classic Page JSON ({ content, size, number, totalElements, totalPages }).
 */
export interface PagedResponse<T> {
  content: T[];
  page?: PageMeta;
  size?: number;
  number?: number;
  totalElements?: number;
  totalPages?: number;
}

export function extractPageMeta<T>(data?: PagedResponse<T>): PageMeta {
  if (!data) {
    return { size: 12, number: 0, totalElements: 0, totalPages: 0 };
  }
  if (data.page) {
    return data.page;
  }
  return {
    size: data.size ?? data.content.length,
    number: data.number ?? 0,
    totalElements: data.totalElements ?? data.content.length,
    totalPages: data.totalPages ?? (data.content.length > 0 ? 1 : 0),
  };
}

export interface CinemaDto {
  id: number;
  name: string;
  address: string;
  city: string;
}

export interface HallDto {
  id: number;
  name: string;
  rows: number;
  cols: number;
  seatCount: number;
}

export interface ShowtimeDto {
  id: number;
  movieId: number;
  movieTitle: string;
  posterUrl?: string | null;
  cinemaId: number;
  cinemaName: string;
  hallId: number;
  hallName: string;
  startTime: string;
  endTime: string;
  basePrice: number;
  hot: boolean;
}

export interface CreateShowtimeRequest {
  movieId: number;
  hallId: number;
  startTime: string;
  basePrice: number;
  hot: boolean;
}

export type SeatType = 'STANDARD' | 'VIP' | 'COUPLE';
export type SeatStatus = 'AVAILABLE' | 'HELD' | 'SOLD';

export interface SeatAvailabilityDto {
  code: string;
  row: string;
  number: number;
  type: SeatType;
  price: number;
  status: SeatStatus;
}

export interface ShowtimeSeatsResponse {
  showtime: ShowtimeDto;
  holdTtlSeconds: number;
  seats: SeatAvailabilityDto[];
}

export interface SeatUpdateMessage {
  showtimeId: number;
  seatCodes: string[];
  status: SeatStatus;
}

export type BookingStatus = 'PENDING' | 'CONFIRMED' | 'CANCELLED' | 'EXPIRED' | 'CHECKED_IN';

export interface BookingSeatDto {
  code: string;
  type: SeatType;
  price: number;
}

export interface BookingDto {
  id: string;
  userId: string;
  showtimeId: number;
  movieTitle: string;
  cinemaName: string;
  hallName: string;
  startTime: string;
  seats: BookingSeatDto[];
  totalAmount: number;
  currency: string;
  status: BookingStatus;
  expiresAt?: string | null;
  ticketCode?: string | null;
  createdAt: string;
}

export interface CreateBookingRequest {
  showtimeId: number;
  seatCodes: string[];
}

export interface QueueJoinResponse {
  token: string;
  position: number;
  admitted: boolean;
}

export interface QueueStatusResponse {
  position: number;
  admitted: boolean;
  estimatedWaitSeconds: number;
}

export interface BookingStatsDto {
  totalBookings?: number;
  totalRevenue?: number;
  revenue?: number;
  currency?: string;
  countsByStatus?: Record<string, number>;
  byStatus?: Record<string, number>;
  statusCounts?: Record<string, number>;
  [key: string]: unknown;
}

export type PaymentStatus = 'PENDING' | 'PROCESSING' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED' | 'REFUNDED';

export interface PaymentDto {
  id: string;
  bookingId: string;
  userId: string;
  amount: number;
  currency: string;
  status: PaymentStatus;
  provider: string;
  transactionRef?: string | null;
  failureReason?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface CheckoutRequest {
  method: 'MOCK_CARD';
  simulate: 'SUCCESS' | 'FAIL';
}

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
  code?: string;
  correlationId?: string;
  timestamp?: string;
  errors?: Record<string, string>;
  unavailableSeats?: string[];
  [key: string]: unknown;
}
