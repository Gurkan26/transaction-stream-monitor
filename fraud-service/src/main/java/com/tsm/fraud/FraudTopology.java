package com.tsm.fraud;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serde;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.errors.StreamsUncaughtExceptionHandler.StreamThreadExceptionResponse;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.state.KeyValueStore;
import org.apache.kafka.streams.state.Stores;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import org.springframework.kafka.config.StreamsBuilderFactoryBeanConfigurer;
import org.springframework.kafka.config.TopicBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * <pre>
 * transactions --> parse --+--> rules + card state --> transactions.evaluated --> PostgreSQL
 *                          +--> (invalid) ----------> transactions.dead-letter
 * </pre>
 */
@Configuration
@EnableKafkaStreams
public class FraudTopology {

    public static final String INPUT = "transactions";
    public static final String EVALUATED = "transactions.evaluated";
    public static final String DEAD_LETTER = "transactions.dead-letter";
    static final String CARD_STATE = "card-state";
    private static final Logger log = LoggerFactory.getLogger(FraudTopology.class);

    public record DeadLetter(String reason, String message) {
    }

    @Bean
    NewTopic inputTopic() {
        return TopicBuilder.name(INPUT).partitions(6).replicas(1).build();
    }

    @Bean
    NewTopic evaluatedTopic() {
        return TopicBuilder.name(EVALUATED).partitions(6).replicas(1).build();
    }

    @Bean
    NewTopic deadLetterTopic() {
        return TopicBuilder.name(DEAD_LETTER).partitions(1).replicas(1).build();
    }

    @Bean
    // Static: the StreamsBuilder needs this bean, and this class needs the StreamsBuilder.
    static StreamsBuilderFactoryBeanConfigurer replaceFailedStreamThreads() {
        return factory -> factory.setStreamsUncaughtExceptionHandler(error -> {
            log.error("Stream thread failed, starting a new one", error);
            return StreamThreadExceptionResponse.REPLACE_THREAD;
        });
    }

    @Autowired
    public void build(StreamsBuilder builder, TransactionParser parser, JsonMapper json) {
        builder.addStateStore(Stores.keyValueStoreBuilder(
                Stores.persistentKeyValueStore(CARD_STATE), Serdes.String(), serde(json, CardState.class)));

        // The dead letter keeps the original text, so parsing results travel together with it.
        record Parsed(String message, TransactionParser.Result result) {
        }
        KStream<String, Parsed> parsed = builder
                .stream(INPUT, Consumed.with(Serdes.String(), Serdes.String()))
                .mapValues((key, message) -> new Parsed(message, parser.parse(key, message)));

        parsed.filterNot((key, p) -> p.result().isValid())
                .mapValues(p -> new DeadLetter(p.result().error(), p.message()))
                .to(DEAD_LETTER, Produced.with(Serdes.String(), serde(json, DeadLetter.class)));

        parsed.filter((key, p) -> p.result().isValid())
                .mapValues(p -> p.result().transaction())
                .process(RuleProcessor::new, CARD_STATE)
                .to(EVALUATED, Produced.with(Serdes.String(), serde(json, EvaluatedTransaction.class)));
    }

    private static class RuleProcessor implements Processor<String, Transaction, String, EvaluatedTransaction> {

        private ProcessorContext<String, EvaluatedTransaction> context;
        private KeyValueStore<String, CardState> store;

        @Override
        public void init(ProcessorContext<String, EvaluatedTransaction> context) {
            this.context = context;
            this.store = context.getStateStore(CARD_STATE);
        }

        @Override
        public void process(Record<String, Transaction> record) {
            Transaction transaction = record.value();
            CardState stored = store.get(record.key());
            CardState state = stored == null ? CardState.empty() : stored;
            if (state.hasSeen(transaction)) {
                return; // a duplicate must not be counted twice by the rules
            }
            List<Alert> alerts = FraudRules.evaluate(state, transaction);
            store.put(record.key(), state.add(transaction, FraudRules.amountToCount(state, transaction)));
            context.forward(record.withValue(new EvaluatedTransaction(transaction, alerts)));
        }
    }

    static <T> Serde<T> serde(JsonMapper json, Class<T> type) {
        Serializer<T> serializer = (topic, value) -> value == null ? null : json.writeValueAsBytes(value);
        Deserializer<T> deserializer = (topic, bytes) -> bytes == null ? null : json.readValue(bytes, type);
        return Serdes.serdeFrom(serializer, deserializer);
    }
}
