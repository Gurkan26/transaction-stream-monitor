package com.tsm.fraud;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record Transaction(UUID transactionId, String cardId, BigDecimal amount, String currency,
                          City city, Channel channel, Instant occurredAt) {

    public enum Channel { POS, ONLINE }
}
