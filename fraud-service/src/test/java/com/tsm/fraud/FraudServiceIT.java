package com.tsm.fraud;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.StreamsBuilderFactoryBean;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.tsm.fraud.TestTransactions.at;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** The failure scenarios from the README against a real Kafka and PostgreSQL. */
@SpringBootTest
@Testcontainers
class FraudServiceIT {

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.2.2")
            .withEnv("KAFKA_TRANSACTION_STATE_LOG_MIN_ISR", "1")
            .withEnv("KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR", "1");

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JsonMapper json;
    @Autowired JdbcClient jdbc;
    @Autowired StreamsBuilderFactoryBean streams;
    @Autowired EvaluatedTransactionWriter writer;

    private final String card = "CARD-" + UUID.randomUUID();

    private void send(Transaction t) {
        kafka.send(FraudTopology.INPUT, t.cardId(), json.writeValueAsString(t)).join();
    }

    private long count(String table) {
        String sql = table.equals("alert")
                ? "SELECT count(*) FROM fraud.alert JOIN fraud.card_transaction USING (transaction_id) WHERE card_id = ?"
                : "SELECT count(*) FROM fraud.card_transaction WHERE card_id = ?";
        return jdbc.sql(sql).param(card).query(Long.class).single();
    }

    private void awaitTransactions(long expected) {
        await().atMost(Duration.ofSeconds(40)).untilAsserted(
                () -> assertThat(count("card_transaction")).isEqualTo(expected));
    }

    @Test
    void theRuleStillCountsCorrectlyAfterLosingItsLocalState() {
        for (int i = 0; i < 4; i++) {
            send(at(card, i));
        }
        awaitTransactions(4);

        streams.stop();
        streams.setCleanupConfig(new org.springframework.kafka.core.CleanupConfig(true, false));
        streams.start(); // the local state directory is gone; Kafka's changelog has to restore it

        send(at(card, 5));
        awaitTransactions(5);
        assertThat(count("alert")).isEqualTo(1);
    }

    @Test
    void aDuplicateMessageIsStoredOnce() {
        Transaction t = at(card, 0);
        send(t);
        send(t);
        send(at(card, 1));
        awaitTransactions(2);
    }

    @Test
    void redeliveryToTheDatabaseWriterIsHarmless() {
        var alert = new Alert(Alert.Rule.VELOCITY, "test");
        String message = json.writeValueAsString(new EvaluatedTransaction(at(card, 0), List.of(alert)));
        var record = new ConsumerRecord<>(FraudTopology.EVALUATED, 0, 0L, card, message);
        writer.write(List.of(record));
        writer.write(List.of(record));
        assertThat(count("card_transaction")).isEqualTo(1);
        assertThat(count("alert")).isEqualTo(1);
    }

    @Test
    void aBrokenMessageDoesNotBlockTheOnesBehindIt() {
        kafka.send(FraudTopology.INPUT, card, "{broken").join();
        send(at(card, 0));
        awaitTransactions(1);
    }
}
