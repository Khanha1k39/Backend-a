CREATE TABLE cinema (
    id      BIGSERIAL PRIMARY KEY,
    name    VARCHAR(200) NOT NULL,
    address VARCHAR(500) NOT NULL,
    city    VARCHAR(100) NOT NULL
);

CREATE TABLE hall (
    id        BIGSERIAL PRIMARY KEY,
    cinema_id BIGINT NOT NULL REFERENCES cinema(id) ON DELETE CASCADE,
    name      VARCHAR(100) NOT NULL,
    rows      INTEGER NOT NULL,
    cols      INTEGER NOT NULL,
    CONSTRAINT uq_hall_cinema_name UNIQUE (cinema_id, name)
);

CREATE TABLE seat (
    id          BIGSERIAL PRIMARY KEY,
    hall_id     BIGINT NOT NULL REFERENCES hall(id) ON DELETE CASCADE,
    code        VARCHAR(10) NOT NULL,
    row_label   VARCHAR(5) NOT NULL,
    seat_number INTEGER NOT NULL,
    seat_type   VARCHAR(20) NOT NULL,
    CONSTRAINT uq_seat_hall_code UNIQUE (hall_id, code)
);

CREATE TABLE showtime (
    id          BIGSERIAL PRIMARY KEY,
    movie_id    BIGINT NOT NULL,
    movie_title VARCHAR(255) NOT NULL,
    poster_url  VARCHAR(500) NOT NULL,
    hall_id     BIGINT NOT NULL REFERENCES hall(id) ON DELETE RESTRICT,
    start_time  TIMESTAMPTZ NOT NULL,
    end_time    TIMESTAMPTZ NOT NULL,
    base_price  NUMERIC(12, 0) NOT NULL,
    hot         BOOLEAN NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_hall_cinema_id ON hall (cinema_id);
CREATE INDEX idx_seat_hall_id ON seat (hall_id);
CREATE INDEX idx_showtime_hall_window ON showtime (hall_id, start_time, end_time);
CREATE INDEX idx_showtime_movie_start ON showtime (movie_id, start_time);
CREATE INDEX idx_showtime_start_time ON showtime (start_time);
