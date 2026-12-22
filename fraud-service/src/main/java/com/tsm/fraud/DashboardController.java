package com.tsm.fraud;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Read-only API for the React dashboard. */
@RestController
@RequestMapping("/api")
class DashboardController {

    private static final int MAX_LIMIT = 200;
    private final JdbcClient jdbc;

    DashboardController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record TransactionView(UUID transactionId, String cardId, BigDecimal amount, String currency, String city,
                           String channel, Instant occurredAt, String rules) {
    }

    record AlertView(UUID transactionId, String rule, String detail, Instant createdAt, String cardId,
                     BigDecimal amount, String currency, String city) {
    }

    /** p95LatencyMs is null when nothing arrived in the last minute. */
    record Stats(long transactionsLastMinute, long alertsLastHour, Double p95LatencyMs) {
    }

    record DailyReport(LocalDate reportDate, long transactionCount, long alertedTransactions,
                       long correctAlerts, long fraudScenarios, long detectedScenarios,
                       BigDecimal precisionPct, BigDecimal recallPct) {
    }

    @GetMapping("/transactions")
    List<TransactionView> transactions(@RequestParam(defaultValue = "50") int limit) {
        return jdbc.sql("""
                SELECT t.transaction_id, t.card_id, t.amount, t.currency, t.city, t.channel, t.occurred_at,
                       (SELECT string_agg(a.rule, ',' ORDER BY a.rule) FROM fraud.alert a
                        WHERE a.transaction_id = t.transaction_id) AS rules
                FROM fraud.card_transaction t ORDER BY t.occurred_at DESC LIMIT ?""")
                .param(clamp(limit)).query(TransactionView.class).list();
    }

    @GetMapping("/alerts")
    List<AlertView> alerts(@RequestParam(defaultValue = "50") int limit) {
        return jdbc.sql("""
                SELECT a.transaction_id, a.rule, a.detail, a.created_at, t.card_id, t.amount, t.currency, t.city
                FROM fraud.alert a JOIN fraud.card_transaction t USING (transaction_id)
                ORDER BY a.created_at DESC LIMIT ?""")
                .param(clamp(limit)).query(AlertView.class).list();
    }

    @GetMapping("/stats")
    Stats stats() {
        return jdbc.sql("""
                SELECT count(*) AS transactions_last_minute,
                       (SELECT count(*) FROM fraud.alert WHERE created_at > now() - interval '1 hour')
                           AS alerts_last_hour,
                       percentile_cont(0.95) WITHIN GROUP (
                           ORDER BY extract(epoch FROM recorded_at - published_at) * 1000) AS p95_latency_ms
                FROM fraud.card_transaction WHERE occurred_at > now() - interval '1 minute'""")
                .query(Stats.class).single();
    }

    @GetMapping("/reports")
    List<DailyReport> reports() {
        return jdbc.sql("""
                SELECT report_date, transaction_count, alerted_transactions, correct_alerts, fraud_scenarios,
                       detected_scenarios, precision_pct, recall_pct
                FROM reporting.daily_report ORDER BY report_date DESC LIMIT 30""")
                .query(DailyReport.class).list();
    }

    private static int clamp(int limit) {
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }
}
