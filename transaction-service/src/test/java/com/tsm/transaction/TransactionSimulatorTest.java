package com.tsm.transaction;

import com.tsm.transaction.Simulated.ScenarioType;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionSimulatorTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");
    private static final CardProfile CARD = new CardProfile("CARD-1", City.ANKARA, 200);
    private final TransactionSimulator simulator = new TransactionSimulator(new Random(42));

    @Test
    void legitimateTransactionsAreNeverLabelled() {
        for (int i = 0; i < 1000; i++) {
            assertThat(simulator.legitimate(CARD, NOW).label()).isNull();
        }
    }

    @Test
    void everyScenarioContainsFraudOnTheChosenCardInTimeOrder() {
        var seen = EnumSet.noneOf(ScenarioType.class);
        for (int i = 0; i < 200; i++) {
            var scenario = simulator.fraudScenario(CARD, NOW);
            assertThat(scenario).anyMatch(s -> s.label() != null);
            assertThat(scenario).allMatch(s -> s.transaction().cardId().equals("CARD-1"));
            assertThat(scenario).extracting(s -> s.transaction().occurredAt()).isSorted();
            assertThat(scenario.getLast().transaction().occurredAt()).isBefore(NOW.plus(Duration.ofMinutes(5)));
            scenario.stream().filter(s -> s.label() != null).forEach(s -> seen.add(s.label().type()));
        }
        assertThat(seen).containsExactlyInAnyOrder(ScenarioType.values());
    }

    @Test
    void clonedCardIsUsedInTwoDifferentCities() {
        for (int i = 0; i < 200; i++) {
            var scenario = simulator.fraudScenario(CARD, NOW);
            if (scenario.getLast().label().type() == ScenarioType.CLONED_CARD) {
                assertThat(scenario.getFirst().transaction().city()).isEqualTo(City.ANKARA);
                assertThat(scenario.getLast().transaction().city()).isNotEqualTo(City.ANKARA);
            }
        }
    }
}
