-- Parameters: report_date. Safe to run again for the same day: the row is replaced.
-- Load-test cards are left out. Days are days in Istanbul.
WITH bounds AS (
    SELECT %(report_date)s::date::timestamp AT TIME ZONE 'Europe/Istanbul' AS day_start,
           (%(report_date)s::date + 1)::timestamp AT TIME ZONE 'Europe/Istanbul' AS day_end
), day_transactions AS (
    SELECT t.transaction_id,
           EXISTS (SELECT 1 FROM fraud.alert a WHERE a.transaction_id = t.transaction_id) AS alerted,
           l.scenario_id
    FROM fraud.card_transaction t
    CROSS JOIN bounds b
    LEFT JOIN simulation.fraud_label l USING (transaction_id)
    WHERE t.occurred_at >= b.day_start AND t.occurred_at < b.day_end
      AND t.card_id NOT LIKE 'LOAD-%%'
), totals AS (
    SELECT count(*) AS transaction_count,
           count(*) FILTER (WHERE alerted) AS alerted_transactions,
           count(*) FILTER (WHERE alerted AND scenario_id IS NOT NULL) AS correct_alerts,
           count(DISTINCT scenario_id) AS fraud_scenarios,
           -- A scenario counts as detected when at least one of its transactions raised an alert.
           count(DISTINCT scenario_id) FILTER (WHERE alerted) AS detected_scenarios
    FROM day_transactions
)
INSERT INTO reporting.daily_report
    (report_date, transaction_count, alerted_transactions, correct_alerts, fraud_scenarios, detected_scenarios,
     precision_pct, recall_pct)
SELECT %(report_date)s::date, transaction_count, alerted_transactions, correct_alerts, fraud_scenarios,
       detected_scenarios,
       round(100.0 * correct_alerts / nullif(alerted_transactions, 0), 2),
       round(100.0 * detected_scenarios / nullif(fraud_scenarios, 0), 2)
FROM totals
WHERE transaction_count > 0  -- no row for a day without data
ON CONFLICT (report_date) DO UPDATE SET
    transaction_count = excluded.transaction_count,
    alerted_transactions = excluded.alerted_transactions,
    correct_alerts = excluded.correct_alerts,
    fraud_scenarios = excluded.fraud_scenarios,
    detected_scenarios = excluded.detected_scenarios,
    precision_pct = excluded.precision_pct,
    recall_pct = excluded.recall_pct,
    generated_at = now()
RETURNING transaction_count;
