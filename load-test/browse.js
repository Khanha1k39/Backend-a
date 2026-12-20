/**
 * k6 Read-Heavy Browse Load Test
 *
 * Simulates ramping traffic browsing movies, search, showtimes, and seat maps
 * (all public endpoints, exercising Redis caching, Elasticsearch, and gRPC).
 *
 * Usage:
 *   docker run --rm -i grafana/k6 run - < load-test/browse.js
 */
import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = (__ENV.BASE_URL || 'http://host.docker.internal:8080').replace(/\/$/, '');

export const options = {
  scenarios: {
    browse_ramp: {
      executor: 'ramping-arrival-rate',
      startRate: 10,
      timeUnit: '1s',
      preAllocatedVUs: 30,
      maxVUs: 150,
      stages: [
        { target: 30, duration: '30s' },
        { target: 80, duration: '1m' },
        { target: 120, duration: '45s' },
        { target: 20, duration: '30s' },
      ],
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{endpoint:movies}': ['p(95)<300'],
    'http_req_duration{endpoint:movie_detail}': ['p(95)<250'],
    'http_req_duration{endpoint:showtimes}': ['p(95)<350'],
    'http_req_duration{endpoint:seat_map}': ['p(95)<450'],
  },
};

export function setup() {
  const moviesRes = http.get(`${BASE_URL}/api/movies?status=NOW_SHOWING&page=0&size=12`);
  const showtimesRes = http.get(`${BASE_URL}/api/showtimes`);

  const movieIds = moviesRes.status === 200
    ? (moviesRes.json('content') || []).map((m) => m.id)
    : [1, 2, 3];
  const showtimeIds = showtimesRes.status === 200
    ? (showtimesRes.json() || []).map((s) => s.id)
    : [1];

  return {
    movieIds: movieIds.length > 0 ? movieIds : [1],
    showtimeIds: showtimeIds.length > 0 ? showtimeIds : [1],
  };
}

export default function (data) {
  const movieId = data.movieIds[Math.floor(Math.random() * data.movieIds.length)];
  const showtimeId = data.showtimeIds[Math.floor(Math.random() * data.showtimeIds.length)];

  const r1 = http.get(`${BASE_URL}/api/movies?status=NOW_SHOWING&page=0&size=12`, {
    tags: { endpoint: 'movies' },
  });
  check(r1, { 'GET /api/movies 200': (r) => r.status === 200 });

  const r2 = http.get(`${BASE_URL}/api/movies/${movieId}`, {
    tags: { endpoint: 'movie_detail' },
  });
  check(r2, { 'GET /api/movies/{id} 200': (r) => r.status === 200 });

  const r3 = http.get(`${BASE_URL}/api/showtimes?movieId=${movieId}`, {
    tags: { endpoint: 'showtimes' },
  });
  check(r3, { 'GET /api/showtimes 200': (r) => r.status === 200 });

  const r4 = http.get(`${BASE_URL}/api/bookings/showtimes/${showtimeId}/seats`, {
    tags: { endpoint: 'seat_map' },
  });
  check(r4, { 'GET /api/bookings/showtimes/{id}/seats 200': (r) => r.status === 200 });

  sleep(0.3);
}
