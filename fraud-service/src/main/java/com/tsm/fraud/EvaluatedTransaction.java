package com.tsm.fraud;

import java.util.List;

/** One message for a transaction and its alerts, so they are always stored together. */
public record EvaluatedTransaction(Transaction transaction, List<Alert> alerts) {
}
