# Working on this repo

Built from the Valxel template for an API service (Java 21, Spring Boot). README.md explains the design; this file is
what to know before changing it.

## Commands

```bash
./gradlew test                 # unit tests and coverage (build/reports/jacoco)
./gradlew contractTest         # verify consumer pacts in src/test/resources/pacts
./gradlew check                # everything CI runs
```

Run them before you call a change done.

## Where a change goes

| To change | Edit |
| --- | --- |
| Endpoints and their logic | a package per domain under `src/main/java/com/valxel/service/` (the template's `greeting/` example isn't in a product's repo: `.valxel/examples.yaml`) |
| The API contract | `api/openapi.yaml`, approved at G4. The build generates an interface per path group and the DTOs (`com.valxel.service.api`, in `build/generated/openapi`): a controller implements the interface, never its own `@GetMapping`. Consumers' pacts in `src/test/resources/pacts` |
| Who may call which endpoint (approved at G4) | `access.yaml`; security wiring in `config/SecurityConfig.java` |
| Events this service publishes | `events/` (`Events`, `EventContracts`) and `contracts/` |
| Configuration | `src/main/resources/application.yaml` |
| What the image is checked against | `conformance.yaml`: add a step for your first endpoint |
| Load tests | `perf/smoke.js`, `perf/load.js`: your API's hot paths |

## Conventions

- State changes are published to Kafka first (VX-16, `Events`), never written around it.
- New behavior goes behind the feature's flag (`flags/`); count what the goal measures with `ProductEvents`.
- Audit with `Auditor` (ids only); a record that can't be published fails the request for PHI and payments.
- No PHI or tokens in logs, spans, events or error reports.

## Don't edit

- `src/test/java/com/valxel/service/probe/`: the test-only endpoint the platform's own tests (security, metrics) call.
- Platform packages (`audit`, `events`, `flags`, `outcomes`, `observability`): change them in the template, not per product, so every service keeps the same contracts.
- `.github/workflows/security.yml` and `.github/scripts/`: managed by the platform.
