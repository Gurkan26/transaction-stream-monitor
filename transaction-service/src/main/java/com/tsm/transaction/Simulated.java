package com.tsm.transaction;

import java.util.UUID;

/** A transaction plus the simulator's private knowledge about it. label is null when legitimate. */
public record Simulated(Transaction transaction, Label label) {

    public record Label(UUID scenarioId, ScenarioType type) {
    }

    public enum ScenarioType { CARD_TESTING, CLONED_CARD, STOLEN_CARD }
}
