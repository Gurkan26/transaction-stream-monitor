package com.tsm.fraud;

import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.stream.Stream;

@Component
public class TransactionParser {

    private final JsonMapper json;

    public TransactionParser(JsonMapper json) {
        this.json = json;
    }

    /** Exactly one of transaction and error is set. */
    public record Result(Transaction transaction, String error) {
        boolean isValid() {
            return error == null;
        }
    }

    public Result parse(String key, String message) {
        if (message == null) {
            return new Result(null, "empty message");
        }
        Transaction t;
        try {
            t = json.readValue(message, Transaction.class);
        } catch (JacksonException e) {
            return new Result(null, "invalid JSON: " + e.getOriginalMessage());
        }
        if (t == null || Stream.of(t.transactionId(), t.cardId(), t.amount(), t.currency(), t.city(), t.channel(),
                t.occurredAt()).anyMatch(java.util.Objects::isNull)) {
            return new Result(null, "missing field");
        }
        if (t.amount().signum() <= 0) {
            return new Result(null, "amount must be positive");
        }
        if (!t.cardId().equals(key)) {
            return new Result(null, "message key is not the cardId"); // ordering would not be guaranteed
        }
        return new Result(t, null);
    }
}
