#!/bin/bash
# Runs once, when the database volume is empty. Every service owns one schema and has its own login.
set -euo pipefail
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" <<'SQL'
-- Local development passwords. The ports are only published on 127.0.0.1.
CREATE ROLE simulation_app LOGIN PASSWORD 'simulation_app';
CREATE ROLE fraud_app      LOGIN PASSWORD 'fraud_app';
CREATE ROLE reporting_app  LOGIN PASSWORD 'reporting_app';
CREATE ROLE airflow        LOGIN PASSWORD 'airflow';
CREATE DATABASE airflow OWNER airflow;

CREATE SCHEMA simulation AUTHORIZATION simulation_app;
CREATE SCHEMA fraud      AUTHORIZATION fraud_app;
CREATE SCHEMA reporting  AUTHORIZATION reporting_app;

-- The report compares both sides; fraud_app deliberately cannot read the answer key.
GRANT USAGE ON SCHEMA simulation, fraud TO reporting_app;
ALTER DEFAULT PRIVILEGES FOR ROLE simulation_app IN SCHEMA simulation GRANT SELECT ON TABLES TO reporting_app;
ALTER DEFAULT PRIVILEGES FOR ROLE fraud_app      IN SCHEMA fraud      GRANT SELECT ON TABLES TO reporting_app;

SET ROLE reporting_app;
CREATE TABLE reporting.daily_report (
    report_date          date PRIMARY KEY,
    transaction_count    bigint NOT NULL,
    alerted_transactions bigint NOT NULL,
    correct_alerts       bigint NOT NULL,
    fraud_scenarios      bigint NOT NULL,
    detected_scenarios   bigint NOT NULL,
    precision_pct        numeric(5, 2),  -- null when there were no alerts
    recall_pct           numeric(5, 2),  -- null when there was no fraud
    generated_at         timestamptz NOT NULL DEFAULT now()
);
GRANT USAGE ON SCHEMA reporting TO fraud_app;
GRANT SELECT ON reporting.daily_report TO fraud_app;
SQL
