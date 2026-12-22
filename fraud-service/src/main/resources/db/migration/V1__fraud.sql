CREATE TABLE card_transaction (
    transaction_id uuid PRIMARY KEY,           -- makes redelivered messages harmless
    card_id        text NOT NULL,
    amount         numeric(12, 2) NOT NULL,
    currency       text NOT NULL,
    city           text NOT NULL,
    channel        text NOT NULL,
    occurred_at    timestamptz NOT NULL,       -- event time
    published_at   timestamptz NOT NULL,       -- when the producer sent it to Kafka
    recorded_at    timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX card_transaction_occurred_at ON card_transaction (occurred_at DESC);

CREATE TABLE alert (
    transaction_id uuid NOT NULL REFERENCES card_transaction,
    rule           text NOT NULL,
    detail         text NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (transaction_id, rule)
);
CREATE INDEX alert_created_at ON alert (created_at DESC);
