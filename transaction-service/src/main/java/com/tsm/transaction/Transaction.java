package com.tsm.transaction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** The message on the "transactions" topic. occurredAt is event time, not processing time. */
public record Transaction(UUID transactionId, String cardId, BigDecimal amount, String currency,
                          City city, Channel channel, Instant occurredAt) {

    public enum Channel { POS, ONLINE }
}
