package com.tsm.fraud;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What the rules remember about one card. Immutable; kept in a Kafka Streams state store.
 *
 * @param recent       transactions of the last RETENTION, ordered by event time
 * @param amountCount  number of transactions behind averageAmount
 */
public record CardState(List<Transaction> recent, long amountCount, double averageAmount) {

    /** Long enough to fly between any two of the cities, which the travel rule needs. */
    static final Duration RETENTION = Duration.ofHours(2);
    /** Bounds the state of a single very busy card. */
    static final int MAX_RECENT = 200;

    public static CardState empty() {
        return new CardState(List.of(), 0, 0);
    }

    public boolean hasSeen(Transaction transaction) {
        return recent.stream().anyMatch(t -> t.transactionId().equals(transaction.transactionId()));
    }

    /** amountToCount can be lower than the real amount; see FraudRules.amountToCount. */
    public CardState add(Transaction transaction, double amountToCount) {
        var updated = new ArrayList<>(recent);
        updated.add(transaction);
        updated.sort(Comparator.comparing(Transaction::occurredAt));
        Instant oldestToKeep = updated.getLast().occurredAt().minus(RETENTION);
        updated.removeIf(t -> t.occurredAt().isBefore(oldestToKeep));
        if (updated.size() > MAX_RECENT) {
            updated.subList(0, updated.size() - MAX_RECENT).clear();
        }
        long count = amountCount + 1;
        double average = averageAmount + (amountToCount - averageAmount) / count;
        return new CardState(List.copyOf(updated), count, average);
    }
}
