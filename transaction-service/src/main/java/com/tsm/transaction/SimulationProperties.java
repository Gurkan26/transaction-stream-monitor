package com.tsm.transaction;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("simulation")
public record SimulationProperties(boolean enabled, int cards, double transactionsPerSecond,
                                   double secondsBetweenScenarios) {
}
