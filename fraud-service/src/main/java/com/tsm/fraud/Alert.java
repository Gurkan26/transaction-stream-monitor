package com.tsm.fraud;

public record Alert(Rule rule, String detail) {

    public enum Rule { VELOCITY, IMPOSSIBLE_TRAVEL, UNUSUAL_AMOUNT }
}
