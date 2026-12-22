package com.tsm.transaction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;

@Component
@ConditionalOnProperty("simulation.enabled")
class SimulationRunner {

    private static final Logger log = LoggerFactory.getLogger(SimulationRunner.class);
    private static final long TICK_MILLIS = 200;
    private static final int HISTORY_PER_CARD = 10;
    private static final Duration HISTORY = Duration.ofHours(24);

    private final SimulationProperties properties;
    private final SimulationRepository repository;
    private final TransactionPublisher publisher;
    private final Random random = new Random();
    private final TransactionSimulator simulator = new TransactionSimulator(random);
    private final PriorityQueue<Simulated> scheduled =
            new PriorityQueue<>(Comparator.comparing((Simulated s) -> s.transaction().occurredAt()));
    private volatile List<CardProfile> cards = List.of();

    SimulationRunner(SimulationProperties properties, SimulationRepository repository,
                     TransactionPublisher publisher) {
        this.properties = properties;
        this.repository = repository;
        this.publisher = publisher;
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        List<CardProfile> existing = repository.findProfiles();
        if (existing.isEmpty()) {
            existing = simulator.createProfiles(properties.cards());
            publishHistory(existing);
            repository.saveProfiles(existing);
        }
        cards = existing;
        log.info("Simulating {} cards at {} transactions/s", cards.size(), properties.transactionsPerSecond());
    }

    /** One simulated day, so the "usual amount" rule and the first nightly report have data to work with. */
    private void publishHistory(List<CardProfile> profiles) {
        Instant from = Instant.now().minus(HISTORY);
        var history = new ArrayList<Simulated>();
        for (CardProfile card : profiles) {
            for (int i = 0; i < HISTORY_PER_CARD; i++) {
                history.add(simulator.legitimate(card, from.plusMillis(random.nextLong(HISTORY.toMillis()))));
            }
        }
        for (int i = 0; i < profiles.size() / 20; i++) {
            long latestStart = HISTORY.minusMinutes(5).toMillis();
            history.addAll(simulator.fraudScenario(anyOf(profiles), from.plusMillis(random.nextLong(latestStart))));
        }
        history.sort(Comparator.comparing((Simulated s) -> s.transaction().occurredAt()));
        repository.saveLabels(history);
        history.forEach(s -> publisher.publish(s.transaction()));
        publisher.flush();
        log.info("Published {} historical transactions", history.size());
    }

    @Scheduled(fixedRate = TICK_MILLIS)
    void tick() {
        if (cards.isEmpty()) {
            return;
        }
        Instant now = Instant.now();
        double tickSeconds = TICK_MILLIS / 1000.0;
        for (int i = randomCount(properties.transactionsPerSecond() * tickSeconds); i > 0; i--) {
            scheduled.add(simulator.legitimate(anyOf(cards), now));
        }
        if (random.nextDouble() < tickSeconds / properties.secondsBetweenScenarios()) {
            List<Simulated> scenario = simulator.fraudScenario(anyOf(cards), now);
            repository.saveLabels(scenario);
            scheduled.addAll(scenario);
        }
        while (!scheduled.isEmpty() && !scheduled.peek().transaction().occurredAt().isAfter(now)) {
            publisher.publish(scheduled.poll().transaction());
        }
    }

    /** Turns an average such as 1.3 into 1 or 2 so that the long-run average is right. */
    private int randomCount(double average) {
        int whole = (int) average;
        return whole + (random.nextDouble() < average - whole ? 1 : 0);
    }

    private CardProfile anyOf(List<CardProfile> list) {
        return list.get(random.nextInt(list.size()));
    }
}
