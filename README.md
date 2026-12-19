# Courtly

[![CI](https://github.com/stefankabasaj/Courtly/actions/workflows/ci.yml/badge.svg)](https://github.com/stefankabasaj/Courtly/actions/workflows/ci.yml)

Courtly is a tennis court booking API built with Java 21, Spring Boot 4.1 and PostgreSQL 16. Players can check availability, reserve a court and cancel a booking.

If two players request the same slot, PostgreSQL accepts only one reservation, even when the requests reach different API instances. The winning booking starts as `PENDING`. A successful simulated payment confirms it. If the payment deadline passes, Courtly cancels the unpaid booking and releases the slot.

The API uses one venue timezone. To try it locally, use [Swagger UI or Postman](./Courtly/docs/review-guide.md#start-with-one-booking) and check Mailpit for booking emails.

[Architecture](./Courtly/docs/architecture.md) · [Database model](./Courtly/docs/database.md) · [Review guide](./Courtly/docs/review-guide.md) · [Local setup](./Courtly/docs/local-setup.md) · [Deployment notes](./Courtly/docs/deployment.md) · [Design notes](./Courtly/docs/decisions.md) · [Application docs](./Courtly/README.md) · [Postman collection](./Courtly/Courtly-API.postman_collection.json)

## Access and payments

- JWT authentication with user and admin roles. The API checks account status on every authenticated request.
- Redis rate limits for login attempts.
- Idempotency keys for simulated payments and row locks for concurrent retries.

## Runtime architecture

See the [architecture diagrams](./Courtly/docs/architecture.md) for the runtime components and reservation event flow.

The local Docker Compose stack runs two API replicas behind nginx. PostgreSQL stores application data, including payment results and idempotency records. Redis handles login limits.

Booking changes and outbox events are saved in the same database transaction. A publisher forwards the events to Kafka, and the notification service consumes them to send emails. Delivery is at least once; the notification service tracks sent event IDs in Redis. The [design notes](./Courtly/docs/decisions.md) cover the failure cases and limitations.

Prometheus collects metrics from both services. Grafana includes a provisioned dashboard, and request IDs help trace requests through logs.

## Booking and payment behavior

**Preventing double bookings.** An availability check alone can't stop two requests from taking the same slot. A PostgreSQL exclusion constraint rejects overlapping reservations even when requests reach different API replicas. [Migration](./Courtly/src/main/resources/db/migration/V2__fix_admin_password_and_overlap_constraint.sql)

**Retrying payments.** A row lock on the booking serializes payment attempts. The idempotency fingerprint and response commit with the simulated payment in PostgreSQL and are retained for 24 hours. Concurrent duplicates wait for the first transaction and replay its result. [Concurrency test](./Courtly/src/test/java/com/stefankabasaj/courtly/service/PaymentConcurrencyTest.java)

**Publishing events.** The transactional outbox keeps booking updates and event records together. Publishing to Kafka happens separately, so a broker outage doesn't discard the event record. [Outbox publisher](./Courtly/src/main/java/com/stefankabasaj/courtly/event/OutboxPublisher.java)

## Run locally

From the repository root:

```bash
cd Courtly
cp .env.example .env
```

Configure `.env` before starting, including `JWT_SECRET`, `ADMIN_EMAIL` and an `ADMIN_PASSWORD` of at least 12 characters. The [setup guide](./Courtly/docs/local-setup.md) lists the full configuration.

```bash
docker compose up --build
```

| Service | URL |
| --- | --- |
| Health | http://localhost:8080/api/v1/health |
| Swagger UI | http://localhost:8080/swagger-ui.html |
| OpenAPI JSON | http://localhost:8080/v3/api-docs |
| Mailpit | http://localhost:8025 |
| Prometheus | http://localhost:9090 |
| Grafana | http://localhost:3001 |

## Tests

From the `Courtly` application directory:

```bash
./mvnw test
(cd notification-service && ./mvnw test)
```

PostgreSQL and Redis integration tests use Testcontainers. They require Docker and are skipped when it isn't available.

For the full local stack:

```bash
./scripts/smoke-test.sh
```

The smoke test checks authentication, concurrent bookings, payments and booking emails. It creates a temporary Compose stack and removes its containers and volumes on exit. Check the [script](./Courtly/scripts/smoke-test.sh) for prerequisites and required ports.

[GitHub Actions](https://github.com/stefankabasaj/Courtly/actions/workflows/ci.yml) runs both test suites, builds the API and Docker image, and runs the smoke test. The `coverage-reports` artifact contains separate JaCoCo reports for the API and notification service.

To generate coverage locally, run `./mvnw -Pcoverage verify` in `Courtly/` and in `Courtly/notification-service/`. Reports are under each module's `target/site/jacoco/`. CI publishes coverage reports without enforcing a minimum percentage.

The [dependency scan](https://github.com/stefankabasaj/Courtly/actions/workflows/dependency-security.yml) checks known advisories. The [container release workflow](https://github.com/stefankabasaj/Courtly/actions/workflows/container-release.yml) requires successful CI and security checks before publishing commit-tagged images to GitHub Container Registry. Publishing images does not deploy a server.

## Repository layout

| Path | Contents |
| --- | --- |
| [`Courtly/src/`](./Courtly/src/) | API source and tests |
| [`Courtly/notification-service/`](./Courtly/notification-service/) | Booking email service |
| [`Courtly/docs/`](./Courtly/docs/) | Setup instructions and design notes |
| [`Courtly/pom.xml`](./Courtly/pom.xml) | Dependencies and build configuration |
| [`Courtly/docker-compose.yml`](./Courtly/docker-compose.yml) | Local services |
| [`CONTRIBUTING.md`](./CONTRIBUTING.md) | Contribution guidelines |

## Author

[Stefan Kabasaj](https://github.com/stefankabasaj) — software engineer and former NCAA Division I tennis player at Sacramento State.

[Engineering portfolio](https://stefankabasaj.me) · [Tennis portfolio](https://www.stefkabasaj.com)
