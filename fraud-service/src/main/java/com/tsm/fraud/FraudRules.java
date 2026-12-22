package com.tsm.fraud;

import com.tsm.fraud.Alert.Rule;
import com.tsm.fraud.Transaction.Channel;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Pure functions over (state, transaction): no Kafka, database or clock. All times are event times, so
 * the result does not depend on when, or how late, a message is processed.
 */
public final class FraudRules {

    static final int VELOCITY_COUNT = 5;
    static final Duration VELOCITY_WINDOW = Duration.ofMinutes(1);
    static final double MAX_SPEED_KMH = 900; // about the speed of a passenger jet
    static final int MIN_HISTORY = 5;
    static final double AMOUNT_MULTIPLIER = 5;

    private FraudRules() {
    }

    public static List<Alert> evaluate(CardState state, Transaction transaction) {
        return Stream.of(velocity(state, transaction), impossibleTravel(state, transaction),
                unusualAmount(state, transaction)).flatMap(Optional::stream).toList();
    }

    /** Is there any one-minute window that contains this transaction and at least five in total? */
    private static Optional<Alert> velocity(CardState state, Transaction transaction) {
        var all = new ArrayList<>(state.recent());
        all.add(transaction);
        all.sort(Comparator.comparing(Transaction::occurredAt));
        int position = all.indexOf(transaction);
        for (int first = Math.max(0, position - VELOCITY_COUNT + 1); first <= position; first++) {
            int last = first + VELOCITY_COUNT - 1;
            if (last < all.size() && between(all.get(first), all.get(last)).compareTo(VELOCITY_WINDOW) <= 0) {
                return Optional.of(new Alert(Rule.VELOCITY, "%d transactions within %d seconds".formatted(
                        VELOCITY_COUNT, between(all.get(first), all.get(last)).toSeconds())));
            }
        }
        return Optional.empty();
    }

    /** Online payments are ignored: they say nothing about where the card physically is. */
    private static Optional<Alert> impossibleTravel(CardState state, Transaction transaction) {
        if (transaction.channel() != Channel.POS) {
            return Optional.empty();
        }
        return state.recent().stream()
                .filter(t -> t.channel() == Channel.POS && t.city() != transaction.city())
                .filter(t -> t.city().distanceKm(transaction.city()) > hours(t, transaction) * MAX_SPEED_KMH)
                .min(Comparator.comparing(t -> between(t, transaction)))
                .map(t -> new Alert(Rule.IMPOSSIBLE_TRAVEL, String.format(Locale.ROOT,
                        "%s and %s (%.0f km) within %d seconds", t.city(), transaction.city(),
                        t.city().distanceKm(transaction.city()), between(t, transaction).toSeconds())));
    }

    private static Optional<Alert> unusualAmount(CardState state, Transaction transaction) {
        double amount = transaction.amount().doubleValue();
        if (state.amountCount() < MIN_HISTORY || amount <= state.averageAmount() * AMOUNT_MULTIPLIER) {
            return Optional.empty();
        }
        return Optional.of(new Alert(Rule.UNUSUAL_AMOUNT, String.format(Locale.ROOT,
                "%.2f is %.1f times the card's average of %.2f", amount, amount / state.averageAmount(),
                state.averageAmount())));
    }

    /**
     * An unusual amount counts only up to the alert threshold. One theft then barely moves the card's average,
     * while a customer whose first payments happened to be small stops raising alerts after a few more.
     */
    public static double amountToCount(CardState state, Transaction transaction) {
        double amount = transaction.amount().doubleValue();
        return state.amountCount() < MIN_HISTORY ? amount : Math.min(amount, state.averageAmount() * AMOUNT_MULTIPLIER);
    }

    private static Duration between(Transaction a, Transaction b) {
        return Duration.between(a.occurredAt(), b.occurredAt()).abs();
    }

    private static double hours(Transaction a, Transaction b) {
        return between(a, b).toMillis() / 3_600_000.0;
    }
}
