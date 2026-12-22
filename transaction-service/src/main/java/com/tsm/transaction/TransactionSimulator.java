package com.tsm.transaction;

import com.tsm.transaction.Simulated.Label;
import com.tsm.transaction.Simulated.ScenarioType;
import com.tsm.transaction.Transaction.Channel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Generates behaviour, not rule violations: some fraud is too quiet for the rules to notice and some
 * honest customers look suspicious. Otherwise precision and recall would always be 100%.
 */
public class TransactionSimulator {

    private final RandomGenerator random;

    public TransactionSimulator(RandomGenerator random) {
        this.random = random;
    }

    public List<CardProfile> createProfiles(int count) {
        var profiles = new ArrayList<CardProfile>(count);
        for (int i = 0; i < count; i++) {
            profiles.add(new CardProfile("CARD-%06d".formatted(i), anyCity(), random.nextDouble(100, 800)));
        }
        return profiles;
    }

    public Simulated legitimate(CardProfile card, Instant at) {
        double amount = card.typicalAmount() * random.nextDouble(0.4, 1.8);
        City city = card.homeCity();
        double unusual = random.nextDouble();
        if (unusual < 0.002) {
            amount = card.typicalAmount() * random.nextDouble(5, 12); // a new fridge, not a thief
        } else if (unusual < 0.003) {
            city = otherCity(card.homeCity()); // e.g. a merchant registered in another city
        }
        Channel channel = random.nextDouble() < 0.7 ? Channel.POS : Channel.ONLINE;
        return new Simulated(transaction(card, amount, city, channel, at), null);
    }

    public List<Simulated> fraudScenario(CardProfile card, Instant start) {
        ScenarioType type = ScenarioType.values()[random.nextInt(ScenarioType.values().length)];
        var label = new Label(UUID.randomUUID(), type);
        return switch (type) {
            case CARD_TESTING -> cardTesting(card, start, label);
            case CLONED_CARD -> clonedCard(card, start, label);
            case STOLEN_CARD -> List.of(new Simulated(
                    transaction(card, card.typicalAmount() * random.nextDouble(3, 15), card.homeCity(),
                            Channel.ONLINE, start), label));
        };
    }

    /** Many small online payments to find out whether a stolen number still works. */
    private List<Simulated> cardTesting(CardProfile card, Instant start, Label label) {
        int count = random.nextInt(3, 9);
        var result = new ArrayList<Simulated>(count);
        Instant at = start;
        for (int i = 0; i < count; i++) {
            result.add(new Simulated(
                    transaction(card, random.nextDouble(1, 20), card.homeCity(), Channel.ONLINE, at), label));
            at = at.plusMillis(random.nextLong(2_000, 12_000));
        }
        return result;
    }

    /** The real card is used at home, then its copy is used in another city shortly after. */
    private List<Simulated> clonedCard(CardProfile card, Instant start, Label label) {
        double amount = card.typicalAmount() * random.nextDouble(0.5, 2);
        return List.of(
                new Simulated(transaction(card, amount, card.homeCity(), Channel.POS, start), null),
                new Simulated(transaction(card, amount, otherCity(card.homeCity()), Channel.POS,
                        start.plus(Duration.ofSeconds(random.nextLong(10, 40)))), label));
    }

    private Transaction transaction(CardProfile card, double amount, City city, Channel channel, Instant at) {
        return new Transaction(UUID.randomUUID(), card.cardId(),
                BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP), "TRY", city, channel, at);
    }

    private City anyCity() {
        return City.values()[random.nextInt(City.values().length)];
    }

    private City otherCity(City city) {
        return City.values()[(city.ordinal() + random.nextInt(1, City.values().length)) % City.values().length];
    }
}
