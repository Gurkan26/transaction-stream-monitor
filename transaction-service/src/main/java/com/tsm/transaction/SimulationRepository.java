package com.tsm.transaction;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;

@Repository
class SimulationRepository {

    private final JdbcTemplate jdbc;
    private final JdbcClient client;

    SimulationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.client = JdbcClient.create(jdbc);
    }

    List<CardProfile> findProfiles() {
        return client.sql("SELECT card_id, home_city, typical_amount FROM simulation.card_profile")
                .query((rs, n) -> new CardProfile(rs.getString(1), City.valueOf(rs.getString(2)), rs.getDouble(3)))
                .list();
    }

    void saveProfiles(List<CardProfile> profiles) {
        jdbc.batchUpdate("INSERT INTO simulation.card_profile VALUES (?, ?, ?)", profiles, 500, (ps, p) -> {
            ps.setString(1, p.cardId());
            ps.setString(2, p.homeCity().name());
            ps.setDouble(3, p.typicalAmount());
        });
    }

    void saveLabels(List<Simulated> transactions) {
        var labelled = transactions.stream().filter(s -> s.label() != null).toList();
        jdbc.batchUpdate("INSERT INTO simulation.fraud_label VALUES (?, ?, ?, ?)", labelled, 500, (ps, s) -> {
            ps.setObject(1, s.transaction().transactionId());
            ps.setObject(2, s.label().scenarioId());
            ps.setString(3, s.label().type().name());
            ps.setTimestamp(4, Timestamp.from(s.transaction().occurredAt()));
        });
    }
}
