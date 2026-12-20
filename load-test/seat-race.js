/**
 * k6 Seat Race Test — Concurrency & Double-Booking Proof
 *
 * Fires N VUs (default 1000) simultaneously against POST /api/bookings for the
 * EXACT SAME seat of a single showtime. Asserts that:
 *   - Exactly 1 request succeeds with HTTP 201 Created
 *   - All remaining (N - 1) requests fail cleanly with HTTP 409 Conflict
 *   - Zero 5xx / unexpected status codes occur
 *
 * Usage (Docker):
 *   docker run --rm -i grafana/k6 run - < load-test/seat-race.js
 *   docker run --rm -i -e VUS=1000 -e BASE_URL=http://host.docker.internal:8080 grafana/k6 run - < load-test/seat-race.js
 */
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const VUS = Number(__ENV.VUS || 1000);
const BASE_URL = (__ENV.BASE_URL || 'http://host.docker.internal:8080').replace(/\/$/, '');
const KEYCLOAK_URL = (__ENV.KEYCLOAK_URL || 'http://host.docker.internal:8180').replace(/\/$/, '');
const SHOWTIME_ID_ENV = __ENV.SHOWTIME_ID ? Number(__ENV.SHOWTIME_ID) : null;
const SEAT_CODE_ENV = __ENV.SEAT_CODE || null;

const created201 = new Counter('booking_created_201');
const conflict409 = new Counter('booking_conflict_409');
const rateLimited429 = new Counter('booking_ratelimited_429');
const otherStatus = new Counter('booking_other_status');

export const options = {
  scenarios: {
    seat_race: {
      executor: 'per-vu-iterations',
      vus: VUS,
      iterations: 1,
      maxDuration: '2m',
    },
  },
  thresholds: {
    booking_created_201: ['count==1'],
    booking_conflict_409: [`count==${VUS - 1}`],
    booking_other_status: ['count==0'],
  },
};

function fetchToken(username, password) {
  const url = `${KEYCLOAK_URL}/realms/cinema/protocol/openid-connect/token`;
  const res = http.post(
    url,
    {
      grant_type: 'password',
      client_id: 'cinema-web',
      username,
      password,
    },
    { headers: { 'Content-Type': 'application/x-www-form-urlencoded' } }
  );

  if (res.status !== 200) {
    throw new Error(`Failed to authenticate ${username} at ${url}: HTTP ${res.status} ${res.body}`);
  }
  return res.json('access_token');
}

export function setup() {
  const tokens = [
    fetchToken('user1', 'user1'),
    fetchToken('user2', 'user2'),
  ];

  let showtimeId = SHOWTIME_ID_ENV;
  if (!showtimeId) {
    const stRes = http.get(`${BASE_URL}/api/showtimes`);
    if (stRes.status !== 200) {
      throw new Error(`Failed to list showtimes: HTTP ${stRes.status} ${stRes.body}`);
    }
    const showtimes = stRes.json();
    if (!Array.isArray(showtimes) || showtimes.length === 0) {
      throw new Error('No showtimes returned by /api/showtimes');
    }
    // Prefer a non-hot showtime so virtual queue tokens are not required
    const nonHot = showtimes.find((s) => !s.hot) || showtimes[0];
    showtimeId = nonHot.id;
  }

  let seatCode = SEAT_CODE_ENV;
  if (!seatCode) {
    const seatsRes = http.get(`${BASE_URL}/api/bookings/showtimes/${showtimeId}/seats`);
    if (seatsRes.status !== 200) {
      throw new Error(`Failed to fetch seats for showtime ${showtimeId}: HTTP ${seatsRes.status}`);
    }
    const seats = seatsRes.json('seats') || [];
    const available = seats.find((s) => s.status === 'AVAILABLE');
    if (!available) {
      throw new Error(`No AVAILABLE seat found in showtime ${showtimeId}`);
    }
    seatCode = available.code;
  }

  const runId = `${Date.now()}-${Math.floor(Math.random() * 1e6)}`;
  console.log(`[seat-race] runId=${runId} vus=${VUS} showtimeId=${showtimeId} targetSeat=${seatCode}`);

  return { tokens, showtimeId, seatCode, runId };
}

export default function (data) {
  const token = data.tokens[(__VU - 1) % data.tokens.length];
  const idemKey = `race-${data.runId}-vu-${__VU}`;

  const res = http.post(
    `${BASE_URL}/api/bookings`,
    JSON.stringify({
      showtimeId: data.showtimeId,
      seatCodes: [data.seatCode],
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
        'Idempotency-Key': idemKey,
      },
      tags: { endpoint: 'create_booking' },
    }
  );

  if (res.status === 201) {
    created201.add(1);
  } else if (res.status === 409) {
    conflict409.add(1);
  } else if (res.status === 429) {
    rateLimited429.add(1);
    otherStatus.add(1);
  } else {
    otherStatus.add(1);
  }

  check(res, {
    'status is 201 (winner) or 409 (conflict)': (r) => r.status === 201 || r.status === 409,
  });
}

export function handleSummary(data) {
  const c201 = data.metrics.booking_created_201 ? data.metrics.booking_created_201.values.count : 0;
  const c409 = data.metrics.booking_conflict_409 ? data.metrics.booking_conflict_409.values.count : 0;
  const c429 = data.metrics.booking_ratelimited_429 ? data.metrics.booking_ratelimited_429.values.count : 0;
  const cOther = data.metrics.booking_other_status ? data.metrics.booking_other_status.values.count : 0;
  const dur = data.metrics.http_req_duration ? data.metrics.http_req_duration.values : {};

  const passed = c201 === 1 && c409 === VUS - 1 && cOther === 0;

  const lines = [
    '',
    '==================== SEAT RACE SUMMARY ====================',
    `Target URL:      ${BASE_URL}/api/bookings`,
    `Concurrent VUs:  ${VUS}`,
    `201 Created:     ${c201}  (expected: 1)`,
    `409 Conflict:    ${c409}  (expected: ${VUS - 1})`,
    `429 RateLimit:   ${c429}`,
    `Other Status:    ${cOther}  (expected: 0)`,
    `Latency p50:     ${(dur.med || 0).toFixed(1)} ms`,
    `Latency p95:     ${(dur['p(95)'] || 0).toFixed(1)} ms`,
    `Latency max:     ${(dur.max || 0).toFixed(1)} ms`,
    `Verdict:         ${passed ? 'PASS (zero double bookings!)' : 'FAIL'}`,
    '===========================================================',
    '',
  ];

  return {
    stdout: lines.join('\n'),
  };
}
