package com.tsm.fraud;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * Kafka's exactly-once guarantee ends at Kafka. If this service dies after the database commit but
 * before the offset commit, the batch is delivered again; ON CONFLICT makes that a no-op.
 */
@Component
public class EvaluatedTransactionWriter {

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    EvaluatedTransactionWriter(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    private record Row(EvaluatedTransaction evaluated, Instant publishedAt) {
    }

    private record AlertRow(Transaction transaction, Alert alert) {
    }

    @KafkaListener(topics = FraudTopology.EVALUATED)
    @Transactional
    public void write(List<ConsumerRecord<String, String>> records) {
        List<Row> rows = records.stream()
                .map(r -> new Row(json.readValue(r.value(), EvaluatedTransaction.class),
                        Instant.ofEpochMilli(r.timestamp()))) // Kafka Streams keeps the input's timestamp
                .toList();
        jdbc.batchUpdate("""
                INSERT INTO fraud.card_transaction
                    (transaction_id, card_id, amount, currency, city, channel, occurred_at, published_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING""", rows, 500, (ps, row) -> {
            Transaction t = row.evaluated().transaction();
            ps.setObject(1, t.transactionId());
            ps.setString(2, t.cardId());
            ps.setBigDecimal(3, t.amount());
            ps.setString(4, t.currency());
            ps.setString(5, t.city().name());
            ps.setString(6, t.channel().name());
            ps.setTimestamp(7, Timestamp.from(t.occurredAt()));
            ps.setTimestamp(8, Timestamp.from(row.publishedAt()));
        });
        List<AlertRow> alerts = rows.stream()
                .flatMap(row -> row.evaluated().alerts().stream()
                        .map(a -> new AlertRow(row.evaluated().transaction(), a)))
                .toList();
        jdbc.batchUpdate("INSERT INTO fraud.alert (transaction_id, rule, detail) VALUES (?, ?, ?) "
                + "ON CONFLICT DO NOTHING", alerts, 500, (ps, row) -> {
            ps.setObject(1, row.transaction().transactionId());
            ps.setString(2, row.alert().rule().name());
            ps.setString(3, row.alert().detail());
        });
    }

    /** Retry until the database is back instead of skipping data. */
    @Bean
    static DefaultErrorHandler retryForever() {
        return new DefaultErrorHandler(new FixedBackOff(1000, FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}
