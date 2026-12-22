package com.tsm.fraud;

import com.tsm.fraud.Alert.Rule;
import com.tsm.fraud.Transaction.Channel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.tsm.fraud.TestTransactions.at;
import static com.tsm.fraud.TestTransactions.in;
import static com.tsm.fraud.TestTransactions.withAmount;
import static org.assertj.core.api.Assertions.assertThat;

class FraudRulesTest {

    private static CardState stateOf(Transaction... transactions) {
        CardState state = CardState.empty();
        for (Transaction t : transactions) {
            state = state.add(t, FraudRules.amountToCount(state, t));
        }
        return state;
    }

    private static List<Rule> rules(CardState state, Transaction t) {
        return FraudRules.evaluate(state, t).stream().map(Alert::rule).toList();
    }

    @Test
    void fifthTransactionWithinAMinuteIsAnAlert() {
        var four = stateOf(at("CARD-1", 0), at("CARD-1", 15), at("CARD-1", 30), at("CARD-1", 45));
        assertThat(rules(four, at("CARD-1", 60))).containsExactly(Rule.VELOCITY);
        assertThat(rules(four, at("CARD-1", 61))).isEmpty();
    }

    @Test
    void fourthTransactionIsNotAnAlert() {
        assertThat(rules(stateOf(at("CARD-1", 0), at("CARD-1", 1), at("CARD-1", 2)), at("CARD-1", 3))).isEmpty();
    }

    @Test
    void aLateTransactionIsCountedInTheMinuteItHappened() {
        var state = stateOf(at("CARD-1", 0), at("CARD-1", 10), at("CARD-1", 30), at("CARD-1", 40), at("CARD-1", 900));
        assertThat(rules(state, at("CARD-1", 20))).containsExactly(Rule.VELOCITY);
    }

    @Test
    void twoDistantCitiesWithinAMinuteIsImpossible() {
        var state = stateOf(in(City.ISTANBUL, Channel.POS, 0));
        assertThat(rules(state, in(City.VAN, Channel.POS, 60))).containsExactly(Rule.IMPOSSIBLE_TRAVEL);
    }

    @Test
    void flyingToAnotherCityIsFine() {
        var state = stateOf(in(City.ISTANBUL, Channel.POS, 0));
        assertThat(rules(state, in(City.ANKARA, Channel.POS, 3600))).isEmpty();
    }

    @Test
    void onlinePaymentsDoNotCountAsTravel() {
        var state = stateOf(in(City.ISTANBUL, Channel.POS, 0));
        assertThat(rules(state, in(City.VAN, Channel.ONLINE, 60))).isEmpty();
    }

    @Test
    void amountFarAboveTheCardsAverageIsAnAlert() {
        var state = stateOf(at("CARD-1", 0), at("CARD-1", 1000), at("CARD-1", 2000), at("CARD-1", 3000),
                at("CARD-1", 4000));
        assertThat(rules(state, withAmount("500.01", 5000))).containsExactly(Rule.UNUSUAL_AMOUNT);
        assertThat(rules(state, withAmount("500.00", 5000))).isEmpty();
    }

    @Test
    void aNewCardHasNoUsualAmountYet() {
        assertThat(rules(stateOf(at("CARD-1", 0)), withAmount("99999", 1000))).isEmpty();
    }

    @Test
    void theAverageRecoversWhenTheFirstPaymentsWereUnusuallySmall() {
        var state = stateOf(withAmount("10", 0), withAmount("10", 1000), withAmount("10", 2000),
                withAmount("10", 3000), withAmount("10", 4000));
        int alerts = 0;
        for (int i = 5; i < 25; i++) {
            Transaction normal = withAmount("200", i * 1000);
            alerts += FraudRules.evaluate(state, normal).size();
            state = state.add(normal, FraudRules.amountToCount(state, normal));
        }
        assertThat(alerts).isBetween(1, 10);
        assertThat(rules(state, withAmount("200", 26_000))).isEmpty();
    }

    @Test
    void oneTheftBarelyMovesTheAverage() {
        var state = stateOf(at("CARD-1", 0), at("CARD-1", 1000), at("CARD-1", 2000), at("CARD-1", 3000),
                at("CARD-1", 4000), withAmount("100000", 5000));
        assertThat(state.averageAmount()).isLessThan(200);
    }

    @Test
    void distanceIsRealistic() {
        assertThat(City.ISTANBUL.distanceKm(City.ANKARA)).isBetween(340.0, 360.0);
    }

    @Test
    void stateForgetsOldTransactionsButKeepsTheAverage() {
        var state = stateOf(at("CARD-1", 0), at("CARD-1", 3 * 3600));
        assertThat(state.recent()).hasSize(1);
        assertThat(state.amountCount()).isEqualTo(2);
        assertThat(state.averageAmount()).isEqualTo(100);
    }
}
