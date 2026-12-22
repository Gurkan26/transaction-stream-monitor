package com.tsm.fraud;

import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static com.tsm.fraud.TestTransactions.at;
import static org.assertj.core.api.Assertions.assertThat;

/** Runs the real topology in memory, without a broker. */
class FraudTopologyTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private TopologyTestDriver driver;
    private TestInputTopic<String, String> input;
    private TestOutputTopic<String, String> evaluated;
    private TestOutputTopic<String, String> deadLetters;

    @BeforeEach
    void start() {
        var builder = new StreamsBuilder();
        new FraudTopology().build(builder, new TransactionParser(json), json);
        driver = new TopologyTestDriver(builder.build());
        input = driver.createInputTopic(FraudTopology.INPUT, new StringSerializer(), new StringSerializer());
        evaluated = driver.createOutputTopic(FraudTopology.EVALUATED, new StringDeserializer(), new StringDeserializer());
        deadLetters = driver.createOutputTopic(FraudTopology.DEAD_LETTER, new StringDeserializer(), new StringDeserializer());
    }

    @AfterEach
    void stop() {
        driver.close();
    }

    private void send(Transaction t) {
        input.pipeInput(t.cardId(), json.writeValueAsString(t));
    }

    private List<EvaluatedTransaction> results() {
        return evaluated.readValuesToList().stream()
                .map(v -> json.readValue(v, EvaluatedTransaction.class)).toList();
    }

    @Test
    void aDuplicateIsNeitherForwardedNorCounted() {
        Transaction first = at("CARD-1", 0);
        for (int i = 0; i < 5; i++) {
            send(first);
        }
        assertThat(results()).singleElement().satisfies(r -> {
            assertThat(r.transaction()).isEqualTo(first);
            assertThat(r.alerts()).isEmpty();
        });
    }

    @Test
    void cardsAreCountedSeparately() {
        for (int i = 0; i < 4; i++) {
            send(at("CARD-1", i));
            send(at("CARD-2", i));
        }
        assertThat(results()).hasSize(8).allMatch(r -> r.alerts().isEmpty());
        send(at("CARD-1", 5));
        assertThat(results().getFirst().alerts()).extracting(Alert::rule).containsExactly(Alert.Rule.VELOCITY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "null", "{}", "{\"cardId\":\"CARD-1\"}", "[]"})
    void aBrokenMessageGoesToTheDeadLetterTopicAndProcessingContinues(String broken) {
        input.pipeInput("CARD-1", broken);
        send(at("CARD-1", 0));
        assertThat(results()).hasSize(1);
        var letter = json.readValue(deadLetters.readValue(), FraudTopology.DeadLetter.class);
        assertThat(letter.message()).isEqualTo(broken);
        assertThat(letter.reason()).isNotBlank();
    }

    @Test
    void aMessageWithTheWrongKeyIsRejected() {
        input.pipeInput("CARD-2", json.writeValueAsString(at("CARD-1", 0)));
        assertThat(evaluated.isEmpty()).isTrue();
        assertThat(deadLetters.readValue()).contains("message key is not the cardId");
    }
}
