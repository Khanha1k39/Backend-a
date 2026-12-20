# Load Testing (k6)

All load tests run via the official `grafana/k6` Docker image — no local k6 installation required.

## Prerequisites

1. Start the local stack (`./scripts/dev-up.ps1` or with `-Observability` to watch Grafana dashboards live during tests).
2. Confirm API Gateway (`http://localhost:8080/actuator/health`) and Keycloak (`http://localhost:8180`) are healthy.

## 1. Seat Race Test (`seat-race.js`)

Proves zero double-booking under high concurrency: 1000 VUs simultaneously try to book the **same seat** of one showtime. Thresholds fail unless **exact 1** request receives `201 Created` and **999** receive `409 Conflict`.

### Windows PowerShell
```powershell
Get-Content -Raw load-test/seat-race.js | docker run --rm -i `
  -e BASE_URL=http://host.docker.internal:8080 `
  -e KEYCLOAK_URL=http://host.docker.internal:8180 `
  -e VUS=1000 `
  grafana/k6 run -
```

### Linux / macOS
```bash
docker run --rm -i --add-host=host.docker.internal:host-gateway \
  -e BASE_URL=http://host.docker.internal:8080 \
  -e KEYCLOAK_URL=http://host.docker.internal:8180 \
  -e VUS=1000 \
  grafana/k6 run - < load-test/seat-race.js
```

> **Note on API Gateway rate limiting**: If `api-gateway` enforces a per-IP rate limit and returns `429 Too Many Requests` when 1000 VUs originate from a single host IP, you can also target `booking-service` directly (`-e BASE_URL=http://host.docker.internal:8083`) to isolate the Redis Lua atomic hold + PostgreSQL unique constraint proof.

Optional overrides:
- `-e SHOWTIME_ID=5` — target a specific showtime
- `-e SEAT_CODE=A1` — target a specific seat code
- `-e VUS=200` — run a smaller smoke race first

## 2. Browse Load Test (`browse.js`)

Ramps read traffic across movies, movie detail, showtimes, and seat maps (10 → 120 req/s) with strict p95 latency budgets:

```powershell
Get-Content -Raw load-test/browse.js | docker run --rm -i `
  -e BASE_URL=http://host.docker.internal:8080 `
  grafana/k6 run -
```

## 3. Realistic Booking Flow (`booking-flow.js`)

Exercises the full choreography Saga: browse → seat map → hold random seat → mock checkout → poll until `CONFIRMED`:

```powershell
Get-Content -Raw load-test/booking-flow.js | docker run --rm -i `
  -e BASE_URL=http://host.docker.internal:8080 `
  -e KEYCLOAK_URL=http://host.docker.internal:8180 `
  grafana/k6 run -
```

## Recording Benchmark Results

Export JSON summary with `--summary-export`:

```powershell
docker run --rm -v "${PWD}/load-test:/scripts" grafana/k6 run `
  --summary-export=/scripts/results-seat-race.json `
  /scripts/seat-race.js
```

Record runs in the table below after executing against your environment:

| Date | Test | Target | VUs / RPS | 201 / Confirmed | 409 Conflicts | p50 (ms) | p95 (ms) | Errors | Notes |
|---|---|---|---|---|---|---|---|---|---|
| 2026-12-18 | `seat-race.js` | booking-service (1 replica, 512M RAM) | 1000 VUs | 1 | 999 | 10515.6 | 10641.3 | 0 | PASS — 0 double bookings on seat D5 |
| _YYYY-MM-DD_ | `browse.js` | api-gateway | up to 120 RPS | – | – | _TBD_ | _TBD_ | <1% | _fill after run_ |
| _YYYY-MM-DD_ | `booking-flow.js` | api-gateway | 15 VUs | _TBD_ | _TBD_ | _TBD_ | _TBD_ | <5% | _fill after run_ |
