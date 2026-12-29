package com.valxel.service.security;

import static com.valxel.service.security.RecordDecision.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.Principal;
import java.util.Currency;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class RecordDecisionTest {
    private static final Principal CUSTOMER = () -> "borrower";
    private static final Currency USD = Currency.getInstance("USD");
    private static final Resource LOAN = new Resource("loan", "l1", "north");
    private final AccessPolicy policy = (who, record, op) -> {
        if (!"north".equals(record.tenant())) throw new AccessDeniedException("tenant");
    };

    record Loan(String owner, boolean active, long used) {}
    record Payment(long amount, Currency currency) {}

    @Test
    void loanOwnerAndBothLimitsAreRequired() {
        var limits = new Limits(USD, 5000, 10000);
        var request = new Request<>(LOAN, Action.WRITE, 7, new Payment(4000, USD));
        Rule<Payment, Loan> rule = (who, req, facts) ->
                facts.active() && who.getName().equals(facts.owner())
                        && limits.allows(req.parameters().currency(), req.parameters().amount(), facts.used())
                        ? Result.PERMIT : Result.DENY;
        policy.require(CUSTOMER, request, (p, r) -> new Facts<>(r, 7, new Loan("borrower", true, 6000)), rule);
        for (var facts : Set.of(new Loan("other", true, 0), new Loan("borrower", false, 0),
                new Loan("borrower", true, 8000))) {
            assertThatThrownBy(() -> policy.require(CUSTOMER, request, (p, r) -> new Facts<>(r, 7, facts), rule))
                    .isInstanceOf(AccessDeniedException.class);
        }
        assertThat(limits.allows(USD, 5001, 0)).isFalse();
        assertThat(limits.allows(USD, 0, 0)).isFalse();
        assertThat(limits.allows(USD, 100, Long.MAX_VALUE)).isFalse();
        assertThat(limits.allows(Currency.getInstance("CAD"), 100, 0)).isFalse();
    }

    @Test
    void careTeamPolicyUsesTheSameContract() {
        var patient = new Resource("patient", "p1", "north");
        var read = new Request<>(patient, Action.READ, 2, "clinical-summary");
        Rule<String, Set<String>> member = (who, req, team) ->
                team.contains(who.getName()) ? Result.PERMIT : Result.DENY;
        policy.require(CUSTOMER, read, (p, r) -> new Facts<>(r, 2, Set.of("borrower")), member);
        assertThatThrownBy(() -> policy.require(CUSTOMER, read, (p, r) -> new Facts<>(r, 2, Set.of("other")), member))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void missingFactsAndChangedRecordsStopTheAction() {
        var request = new Request<>(LOAN, Action.WRITE, 7, "cancel");
        Rule<String, String> permit = (p, req, value) -> Result.PERMIT;
        assertThatThrownBy(() -> policy.require(CUSTOMER, request, (p, r) -> null, permit))
                .isInstanceOf(Unavailable.class);
        assertThatThrownBy(() -> policy.require(CUSTOMER, request, (p, r) -> new Facts<>(r, 8, "ok"), permit))
                .isInstanceOf(AccessDeniedException.class);
        var other = new Resource("loan", "l2", "north");
        assertThatThrownBy(() -> policy.require(CUSTOMER, request, (p, r) -> new Facts<>(other, 7, "ok"), permit))
                .isInstanceOf(AccessDeniedException.class);
        var foreign = new Request<>(new Resource("loan", "l1", "south"), Action.WRITE, 7, "cancel");
        assertThatThrownBy(() -> policy.require(CUSTOMER, foreign, (p, r) -> {
            throw new AssertionError("provider called before tenant check");
        }, permit)).isInstanceOf(AccessDeniedException.class);
    }
}
