package com.valxel.service.security;

import java.security.Principal;

/**
 * Record-level authorization: may this caller do this to this record? Call it in every handler
 * that touches a record, after the endpoint's permission check. Deny by throwing
 * {@link org.springframework.security.access.AccessDeniedException} (403).
 */
public interface AccessPolicy {

    void require(Principal caller, Resource resource, Action action);

    /**
     * Apply the existing tenant check before reading facts. Only a positive decision on
     * the named record and version authorizes work. Hold the lock until the write commits
     * or use an atomic update conditioned on the same version and period counter.
     */
    default <P, F> void require(Principal caller, RecordDecision.Request<P> request,
            RecordDecision.Provider<F> provider, RecordDecision.Rule<P, F> rule) {
        Resource target = request.resource();
        if (caller == null || target.tenant() == null || target.tenant().isBlank()) {
            throw new org.springframework.security.access.AccessDeniedException("Record access refused");
        }
        require(caller, target, request.action());
        var facts = provider.load(caller, target);
        if (facts == null) throw new RecordDecision.Unavailable();
        if (!target.equals(facts.resource()) || facts.version() != request.expectedVersion()) {
            throw new org.springframework.security.access.AccessDeniedException("Record changed");
        }
        var result = rule.decide(caller, request, facts.attributes());
        if (result == null || result == RecordDecision.Result.UNAVAILABLE) {
            throw new RecordDecision.Unavailable();
        }
        if (result != RecordDecision.Result.PERMIT) {
            throw new org.springframework.security.access.AccessDeniedException("Record access refused");
        }
    }
}
