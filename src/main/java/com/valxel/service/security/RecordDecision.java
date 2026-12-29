package com.valxel.service.security;

import java.security.Principal;
import java.util.Currency;
import java.util.Objects;

/**
 * Inputs and outputs for an owning service's transactional policy. Never deserialize Facts
 * from a client. The provider reads the record in the same transaction as the write.
 */
public final class RecordDecision {
    private RecordDecision() {}

    public enum Result { PERMIT, DENY, UNAVAILABLE }

    public record Request<P>(Resource resource, Action action, long expectedVersion, P parameters) {
        public Request {
            Objects.requireNonNull(resource);
            Objects.requireNonNull(action);
            Objects.requireNonNull(parameters);
            if (expectedVersion < 0) throw new IllegalArgumentException("Missing record version");
        }
    }

    public record Facts<F>(Resource resource, long version, F attributes) {
        public Facts {
            Objects.requireNonNull(resource);
            Objects.requireNonNull(attributes);
            if (version < 0) throw new IllegalArgumentException("Missing fact version");
        }
    }

    @FunctionalInterface
    public interface Provider<F> {
        /** Return null or throw Unavailable if authoritative facts cannot be obtained. */
        Facts<F> load(Principal caller, Resource resource);
    }

    @FunctionalInterface
    public interface Rule<P, F> {
        Result decide(Principal caller, Request<P> request, F attributes);
    }

    public static final class Unavailable extends RuntimeException {
        public Unavailable() { super("Required authorization facts unavailable"); }
    }

    /** Amounts and totals use the policy currency's minor units. No floating point arithmetic. */
    public record Limits(Currency currency, long perAction, long perPeriod) {
        public Limits {
            Objects.requireNonNull(currency);
            if (perAction <= 0 || perPeriod <= 0) throw new IllegalArgumentException("Invalid limits");
        }

        /** The owner locks the configured period counter and updates it with the business mutation. */
        public boolean allows(Currency unit, long amount, long used) {
            return currency.equals(unit) && amount > 0 && amount <= perAction
                    && used >= 0 && used <= perPeriod && amount <= perPeriod - used;
        }
    }
}
