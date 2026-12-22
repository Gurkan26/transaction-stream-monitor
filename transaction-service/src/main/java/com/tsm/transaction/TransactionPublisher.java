package com.tsm.transaction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class TransactionPublisher {

    public static final String TOPIC = "transactions";
    private static final Logger log = LoggerFactory.getLogger(TransactionPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    TransactionPublisher(KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.kafka = kafka;
        this.json = json;
    }

    /** cardId is the key, so all transactions of a card share a partition and keep their order. */
    public void publish(Transaction transaction) {
        kafka.send(TOPIC, transaction.cardId(), json.writeValueAsString(transaction))
                .whenComplete((result, error) -> {
                    if (error != null) {
                        log.error("Could not publish transaction {}", transaction.transactionId(), error);
                    }
                });
    }

    public void flush() {
        kafka.flush();
    }
}
