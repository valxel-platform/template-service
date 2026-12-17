package com.valxel.service.greeting;

import com.valxel.service.api.GreetingsApi;
import com.valxel.service.api.model.Accepted;
import com.valxel.service.api.model.Greeting;
import com.valxel.service.api.model.SaveGreeting;
import com.valxel.service.audit.Actor;
import com.valxel.service.audit.Auditor;
import com.valxel.service.events.Events;
import com.valxel.service.security.AccessPolicy;
import com.valxel.service.security.Action;
import com.valxel.service.security.Callers;
import com.valxel.service.security.Resource;
import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Versioned API (/api/v1). Change it by expanding (add fields or endpoints), migrating consumers,
 * then contracting in a later version; the contract tests catch accidental breaks.
 * Paths, parameters, validation and DTOs come from api/openapi.yaml through the generated
 * {@link GreetingsApi} (build/generated/openapi); who may call each endpoint is access.yaml.
 */
@RestController
public class GreetingController implements GreetingsApi {

    private final GreetingService service;
    private final Auditor auditor;
    private final Events events;
    private final Callers callers;
    private final AccessPolicy access;

    public GreetingController(
            GreetingService service, Auditor auditor, Events events, Callers callers, AccessPolicy access) {
        this.service = service;
        this.auditor = auditor;
        this.events = events;
        this.callers = callers;
        this.access = access;
    }

    /**
     * Audited like any read of product data: who asked, never what they asked about (the name could
     * be PHI). Replace with your resource type and record ids.
     */
    @Override
    public ResponseEntity<Greeting> getGreeting(String name) {
        Principal caller = caller();
        Greeting greeting = service.greet(name, caller == null ? "" : caller.getName());
        auditor.record("greeting.read", callers.actor(caller), "greeting", List.of());
        return ResponseEntity.ok(greeting);
    }

    /**
     * A command: changes state by publishing one event to Kafka, never by writing a database
     * (constitution VX-16). The answer is 202 once Kafka holds the event; the event workers apply it
     * to the read models. Kafka unavailable means 503 and no change; retry with the same
     * Idempotency-Key and the workers apply it once.
     */
    @Override
    public ResponseEntity<Accepted> saveGreeting(String id, SaveGreeting body, String idempotencyKey) {
        Principal caller = caller();
        String message = service.validate(body);
        // Record level: the caller's tenant. An update of an existing greeting would load its
        // tenant from the read model first: new Resource("greeting", id, existing.tenant()).
        String tenant = callers.tenant(caller);
        access.require(caller, new Resource("greeting", id, tenant), Action.WRITE);
        Actor actor = callers.actor(caller);
        // No change without a record: the record goes first and the request fails if it can't be
        // kept. If the event then can't be published, a failure record follows (same trace id), so
        // the trail never shows a change that didn't happen.
        auditor.record("greeting.save", actor, "greeting", List.of(id));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", id);
        data.put("tenant", tenant); // workers keep it, so reads can be limited to the caller's tenant
        data.put("name", body.getName().strip());
        data.put("message", message);
        data.put("saved_by", actor.id());
        // Retries are recognized per tenant and caller: another caller's key never matches this one.
        String key = idempotencyKey == null || idempotencyKey.isBlank()
                ? null
                : (tenant == null ? "" : tenant) + "\n" + actor.id() + "\n" + idempotencyKey;
        Events.Published published;
        try {
            published = events.publish("greetings", "saved", id, data, key);
        } catch (RuntimeException e) {
            auditor.recordQuietly("greeting.save", actor, "greeting", List.of(id), "failure",
                    "the change could not be recorded; nothing changed", Map.of());
            throw e;
        }
        return ResponseEntity.accepted().body(new Accepted(published.eventId(), Accepted.StatusEnum.ACCEPTED));
    }

    /** The signed-in caller (Spring Security's Authentication), as the request carries it. */
    private static Principal caller() {
        return ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest().getUserPrincipal();
    }
}
