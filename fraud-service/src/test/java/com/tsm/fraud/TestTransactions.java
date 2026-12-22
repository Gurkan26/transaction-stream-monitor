package com.tsm.fraud;

import com.tsm.fraud.Transaction.Channel;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

final class TestTransactions {

    static final Instant NOON = Instant.parse("2026-01-01T12:00:00Z");

    private TestTransactions() {
    }

    static Transaction at(String card, long second) {
        return new Transaction(UUID.randomUUID(), card, new BigDecimal("100.00"), "TRY", City.ISTANBUL,
                Channel.POS, NOON.plusSeconds(second));
    }

    static Transaction in(City city, Channel channel, long second) {
        Transaction t = at("CARD-1", second);
        return new Transaction(t.transactionId(), t.cardId(), t.amount(), t.currency(), city, channel, t.occurredAt());
    }

    static Transaction withAmount(String amount, long second) {
        Transaction t = at("CARD-1", second);
        return new Transaction(t.transactionId(), t.cardId(), new BigDecimal(amount), t.currency(), t.city(),
                t.channel(), t.occurredAt());
    }
}
