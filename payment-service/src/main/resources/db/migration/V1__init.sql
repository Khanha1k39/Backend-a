CREATE TABLE payment (
    id              UUID PRIMARY KEY,
    booking_id      UUID NOT NULL UNIQUE,
    user_id         VARCHAR(100) NOT NULL,
    user_email      VARCHAR(255),
    amount          NUMERIC(15, 2) NOT NULL,
    currency        VARCHAR(10) NOT NULL DEFAULT 'VND',
    status          VARCHAR(20) NOT NULL,
    provider        VARCHAR(50),
    transaction_ref VARCHAR(100) UNIQUE,
    failure_reason  VARCHAR(500),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    version         BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_payment_user_id ON payment (user_id);
CREATE INDEX idx_payment_status ON payment (status);

CREATE TABLE idempotency_key (
    key           VARCHAR(200) NOT NULL,
    user_id       VARCHAR(100) NOT NULL,
    request_hash  VARCHAR(64) NOT NULL,
    response_body TEXT,
    status_code   INT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (key, user_id)
);

CREATE TABLE webhook_event (
    transaction_ref VARCHAR(100) PRIMARY KEY,
    booking_id      UUID NOT NULL,
    status          VARCHAR(20) NOT NULL,
    received_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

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

CREATE TABLE processed_event (
    event_id      UUID PRIMARY KEY,
    processed_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
