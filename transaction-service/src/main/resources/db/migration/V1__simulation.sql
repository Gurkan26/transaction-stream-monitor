CREATE TABLE card_profile (
    card_id        text PRIMARY KEY,
    home_city      text NOT NULL,
    typical_amount numeric(12, 2) NOT NULL
);

-- The answer key. Only the nightly report reads it; fraud-service's database
-- role has no access to this schema.
CREATE TABLE fraud_label (
    transaction_id uuid PRIMARY KEY,
    scenario_id    uuid NOT NULL,
    scenario_type  text NOT NULL,
    occurred_at    timestamptz NOT NULL
);
CREATE INDEX fraud_label_occurred_at ON fraud_label (occurred_at);
