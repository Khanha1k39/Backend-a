/**
 * k6 End-to-End Realistic Booking Flow
 *
 * Simulates real customers:
 *   1. Browse movies & showtimes
 *   2. Inspect seat map and pick a random AVAILABLE seat
 *   3. Hold seat via POST /api/bookings (unique Idempotency-Key)
 *   4. Checkout payment via POST /api/payments/booking/{id}/checkout (MOCK_CARD, SUCCESS)
 *   5. Poll GET /api/bookings/{id} until Saga completes -> CONFIRMED
 *
 * Usage:
 *   docker run --rm -i grafana/k6 run - < load-test/booking-flow.js
 */
import http from 'k6/http';
import { check, group, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

const BASE_URL = (__ENV.BASE_URL || 'http://host.docker.internal:8080').replace(/\/$/, '');
const KEYCLOAK_URL = (__ENV.KEYCLOAK_URL || 'http://host.docker.internal:8180').replace(/\/$/, '');

const bookingsConfirmed = new Counter('flow_bookings_confirmed');
const seatConflicts = new Counter('flow_seat_conflicts');
const confirmationRate = new Rate('flow_confirmation_success_rate');
const sagaConfirmDuration = new Trend('flow_saga_confirm_ms', true);

export const options = {
  stages: [
    { duration: '20s', target: 5 },
    { duration: '1m', target: 15 },
    { duration: '20s', target: 0 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.05'],
    flow_confirmation_success_rate: ['rate>0.95'],
    'http_req_duration{endpoint:hold_seat}': ['p(95)<800'],
    'http_req_duration{endpoint:checkout}': ['p(95)<800'],
    flow_saga_confirm_ms: ['p(95)<10000'],
  },
};

function fetchToken(username, password) {
  const res = http.post(
    `${KEYCLOAK_URL}/realms/cinema/protocol/openid-connect/token`,
    {
      grant_type: 'password',
      client_id: 'cinema-web',
      username,
      password,
    },
    { headers: { 'Content-Type': 'application/x-www-form-urlencoded' } }
  );
  if (res.status !== 200) {
    throw new Error(`Keycloak login failed for ${username}: HTTP ${res.status}`);
  }
  return res.json('access_token');
}

export function setup() {
  const tokens = [
    fetchToken('user1', 'user1'),
    fetchToken('user2', 'user2'),
  ];
  const stRes = http.get(`${BASE_URL}/api/showtimes`);
  if (stRes.status !== 200) {
    throw new Error(`Failed to fetch showtimes: HTTP ${stRes.status}`);
  }
  const showtimes = (stRes.json() || []).filter((s) => !s.hot);
  if (showtimes.length === 0) {
    throw new Error('No non-hot showtimes available for booking-flow test');
  }
  return {
    tokens,
    showtimeIds: showtimes.map((s) => s.id),
    runId: `${Date.now()}`,
  };
}

export default function (data) {
  const token = data.tokens[(__VU - 1) % data.tokens.length];
  const authHeaders = {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${token}`,
  };

  let showtimeId;
  let chosenSeat;

  group('1. Browse & pick available seat', () => {
    http.get(`${BASE_URL}/api/movies?status=NOW_SHOWING&page=0&size=12`, {
      tags: { endpoint: 'movies' },
    });

    showtimeId = data.showtimeIds[Math.floor(Math.random() * data.showtimeIds.length)];
    const seatRes = http.get(`${BASE_URL}/api/bookings/showtimes/${showtimeId}/seats`, {
      tags: { endpoint: 'seat_map' },
    });
    if (seatRes.status === 200) {
      const available = (seatRes.json('seats') || []).filter((s) => s.status === 'AVAILABLE');
      if (available.length > 0) {
        chosenSeat = available[Math.floor(Math.random() * available.length)].code;
      }
    }
  });

  if (!chosenSeat) {
    sleep(1);
    return;
  }

  let bookingId = null;

  group('2. Hold seat (POST /api/bookings)', () => {
    const idemKey = `flow-${data.runId}-vu${__VU}-it${__ITER}`;
    const res = http.post(
      `${BASE_URL}/api/bookings`,
      JSON.stringify({ showtimeId, seatCodes: [chosenSeat] }),
      {
        headers: { ...authHeaders, 'Idempotency-Key': idemKey },
        tags: { endpoint: 'hold_seat' },
      }
    );

    if (res.status === 409) {
      seatConflicts.add(1);
      return;
    }

    const ok = check(res, { 'booking created (201)': (r) => r.status === 201 });
    if (ok) {
      bookingId = res.json('id');
    }
  });

  if (!bookingId) {
    sleep(0.5);
    return;
  }

  group('3. Checkout & poll Saga confirmation', () => {
    // Allow brief window for BookingCreated -> payment-service inbox creation
    sleep(0.5);

    const checkoutStart = Date.now();
    const payIdem = `pay-${data.runId}-vu${__VU}-it${__ITER}`;
    const payRes = http.post(
      `${BASE_URL}/api/payments/booking/${bookingId}/checkout`,
      JSON.stringify({ method: 'MOCK_CARD', simulate: 'SUCCESS' }),
      {
        headers: { ...authHeaders, 'Idempotency-Key': payIdem },
        tags: { endpoint: 'checkout' },
      }
    );

    const payOk = check(payRes, { 'checkout accepted (202)': (r) => r.status === 202 });
    if (!payOk) {
      confirmationRate.add(false);
      return;
    }

    // Poll until CONFIRMED (mock webhook delay default is 1.5s + Kafka outbox relay)
    let confirmed = false;
    for (let attempt = 0; attempt < 20; attempt++) {
      sleep(0.5);
      const pollRes = http.get(`${BASE_URL}/api/bookings/${bookingId}`, {
        headers: authHeaders,
        tags: { endpoint: 'poll_booking' },
      });
      if (pollRes.status === 200 && pollRes.json('status') === 'CONFIRMED') {
        confirmed = true;
        break;
      }
    }

    confirmationRate.add(confirmed);
    if (confirmed) {
      bookingsConfirmed.add(1);
      sagaConfirmDuration.add(Date.now() - checkoutStart);
    }
    check(confirmed, { 'booking reached CONFIRMED via Saga': (v) => v === true });
  });

  sleep(1);
}
