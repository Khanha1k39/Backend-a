-- Core booking tables
CREATE TABLE booking (
    id           UUID PRIMARY KEY,
    user_id      VARCHAR(100) NOT NULL,
    user_email   VARCHAR(255),
    username     VARCHAR(100),
    showtime_id  BIGINT NOT NULL,
    movie_title  VARCHAR(255) NOT NULL,
    cinema_name  VARCHAR(255) NOT NULL,
    hall_name    VARCHAR(100) NOT NULL,
    start_time   TIMESTAMPTZ NOT NULL,
    status       VARCHAR(32) NOT NULL,
    total_amount NUMERIC(15, 2) NOT NULL,
    currency     VARCHAR(10) NOT NULL DEFAULT 'VND',
    expires_at   TIMESTAMPTZ NOT NULL,
    ticket_code  VARCHAR(64) UNIQUE,
    payment_id   UUID,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    version      BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_booking_user_created ON booking (user_id, created_at DESC);
CREATE INDEX idx_booking_status_expires ON booking (status, expires_at) WHERE status = 'PENDING';
CREATE INDEX idx_booking_showtime ON booking (showtime_id);

CREATE TABLE booking_seat (
    id          BIGSERIAL PRIMARY KEY,
    booking_id  UUID NOT NULL REFERENCES booking(id) ON DELETE CASCADE,
    seat_code   VARCHAR(16) NOT NULL,
    seat_type   VARCHAR(32) NOT NULL,
    price       NUMERIC(15, 2) NOT NULL,
    CONSTRAINT uq_booking_seat_booking_code UNIQUE (booking_id, seat_code)
);

CREATE INDEX idx_booking_seat_booking_id ON booking_seat (booking_id);

-- Database-level last line of defense against double-selling a seat
CREATE TABLE sold_seat (
    id          BIGSERIAL PRIMARY KEY,
    showtime_id BIGINT NOT NULL,
    seat_code   VARCHAR(16) NOT NULL,
    booking_id  UUID NOT NULL REFERENCES booking(id),
    sold_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_sold_seat_showtime_code UNIQUE (showtime_id, seat_code)
);

CREATE INDEX idx_sold_seat_showtime ON sold_seat (showtime_id);

-- Transactional Outbox (SPEC §5)
CREATE TABLE outbox_event (
    id            UUID PRIMARY KEY,
    aggregate_id  VARCHAR(100) NOT NULL,
    event_type    VARCHAR(100) NOT NULL,
    topic         VARCHAR(200) NOT NULL,
    payload       TEXT NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at  TIMESTAMPTZ
);

CREATE INDEX idx_outbox_unpublished ON outbox_event (created_at) WHERE published_at IS NULL;

-- Idempotent Kafka consumer inbox (SPEC §5)
CREATE TABLE processed_event (
    event_id      UUID PRIMARY KEY,
    processed_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ShedLock distributed scheduler lock (SPEC §5)
CREATE TABLE shedlock (
    name       VARCHAR(64) PRIMARY KEY,
    lock_until TIMESTAMPTZ NOT NULL,
    locked_at  TIMESTAMPTZ NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
