CREATE TABLE movie (
    id               BIGSERIAL PRIMARY KEY,
    title            VARCHAR(255) NOT NULL,
    description      TEXT NOT NULL,
    duration_minutes INTEGER NOT NULL,
    director         VARCHAR(255) NOT NULL,
    release_date     DATE NOT NULL,
    poster_url       VARCHAR(500) NOT NULL,
    trailer_url      VARCHAR(500),
    rating           DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    age_rating       VARCHAR(20) NOT NULL,
    status           VARCHAR(30) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE movie_genre (
    movie_id BIGINT NOT NULL REFERENCES movie(id) ON DELETE CASCADE,
    genre    VARCHAR(60) NOT NULL,
    PRIMARY KEY (movie_id, genre)
);

CREATE TABLE movie_cast (
    movie_id   BIGINT NOT NULL REFERENCES movie(id) ON DELETE CASCADE,
    cast_order INTEGER NOT NULL,
    actor_name VARCHAR(150) NOT NULL,
    PRIMARY KEY (movie_id, cast_order)
);

CREATE INDEX idx_movie_status ON movie (status);
CREATE INDEX idx_movie_release_date ON movie (release_date DESC);
CREATE INDEX idx_movie_genre_genre ON movie_genre (genre);
