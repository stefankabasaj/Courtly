# A short tour of Courtly

Courtly is a backend portfolio project built around a tennis reservation flow. Payments are simulated, and local emails are captured by Mailpit. There is no customer-facing frontend or public hosted demo in this repository.

## Start with one booking

A player registers, logs in, checks a court's availability and reserves a slot. The booking starts as `PENDING`. An approved simulated payment confirms it; an unpaid booking is cancelled after its payment deadline.

The API reference is in the [application README](../README.md#api). To try the flow locally, follow the [setup guide](local-setup.md), then use Swagger UI at `http://localhost:8080/swagger-ui.html` or import the [Postman collection](../Courtly-API.postman_collection.json).

## Try the failure cases locally

After setting up the local stack, use the Postman collection or Swagger UI to try these scenarios:

| Scenario | Expected behavior |
| --- | --- |
| Reserve two overlapping slots on the same court | One reservation succeeds; the conflicting request returns HTTP 409. |
| Request another player's booking | HTTP 404, without disclosing whether the booking exists. |
| Retry a completed payment with the same idempotency key | The API replays the stored result. |
| Leave a reservation unpaid past its deadline | The expiry job cancels the reservation and releases the slot. |

Use the automated tests below for concurrency and timing-sensitive cases rather than relying on manual requests alone.

## Follow the important paths

| Question | Read | Check |
| --- | --- | --- |
| What happens when two people book the same slot? | [BookingService](../src/main/java/com/stefankabasaj/courtly/service/BookingService.java) and the [PostgreSQL exclusion constraint](../src/main/resources/db/migration/V2__fix_admin_password_and_overlap_constraint.sql) | [BookingRepositoryPostgresTest](../src/test/java/com/stefankabasaj/courtly/repository/BookingRepositoryPostgresTest.java) and the parallel requests in the [smoke test](../scripts/smoke-test.sh) |
| Can a declined retry overwrite a successful payment? | [PaymentService](../src/main/java/com/stefankabasaj/courtly/service/PaymentService.java) locks the booking before checking its status or reading the payment | [PaymentConcurrencyTest](../src/test/java/com/stefankabasaj/courtly/service/PaymentConcurrencyTest.java) uses two transactions; the repository tests also check locking on PostgreSQL |
| What does a repeated payment request return? | [IdempotencyService](../src/main/java/com/stefankabasaj/courtly/idempotency/IdempotencyService.java) scopes keys per caller and persists responses in the payment transaction | [IdempotencyServiceTest](../src/test/java/com/stefankabasaj/courtly/idempotency/IdempotencyServiceTest.java) runs against PostgreSQL |
| How does a committed booking become an email? | [BookingEventRecorder](../src/main/java/com/stefankabasaj/courtly/event/BookingEventRecorder.java), [OutboxPublisher](../src/main/java/com/stefankabasaj/courtly/event/OutboxPublisher.java), then [BookingEventListener](../notification-service/src/main/java/com/stefankabasaj/courtly/notifications/BookingEventListener.java) | [OutboxPublisherTest](../src/test/java/com/stefankabasaj/courtly/event/OutboxPublisherTest.java) and [BookingEventListenerTest](../notification-service/src/test/java/com/stefankabasaj/courtly/notifications/BookingEventListenerTest.java) |
| How are unpaid slots released? | [BookingExpiryJob](../src/main/java/com/stefankabasaj/courtly/service/BookingExpiryJob.java) locks expired pending bookings and records their state changes and events in one transaction | [BookingExpiryJobTest](../src/test/java/com/stefankabasaj/courtly/service/BookingExpiryJobTest.java) and the expiry checks in the smoke test |
| Can a player see another player's booking? | [BookingService](../src/main/java/com/stefankabasaj/courtly/service/BookingService.java) checks ownership and returns 404 for inaccessible bookings | [BookingServiceTest](../src/test/java/com/stefankabasaj/courtly/service/BookingServiceTest.java) and [BookingControllerTest](../src/test/java/com/stefankabasaj/courtly/controller/BookingControllerTest.java) |

## Read the guarantees with their limits

- The database rejects overlapping active bookings on the same court. Adjacent slots are allowed.
- A booking row lock serializes payment attempts for that booking, including requests with different or missing idempotency keys. Idempotency keys additionally replay a completed response.
- Booking changes and outbox records share a database transaction. Publishing and email delivery are at least once; an email can be duplicated after a crash between sending and marking it as sent.
- Sent event IDs are retained in Redis for seven days. Replaying an event after that retention period can send it again.
- Booking times use one venue timezone. Multi-venue timezone support and a real payment provider would need additional work.

The [design notes](decisions.md) explain these decisions and their failure cases.

## Inspect the evidence

[GitHub Actions](https://github.com/stefankabasaj/Courtly/actions/workflows/ci.yml) verifies both Maven projects with coverage, checks a PostgreSQL recovery fixture and runs the full-stack Compose smoke test. The smoke job downloads the verified application packages and checks their SHA-256 hashes before starting the stack. It also tests the recovery helpers, validates Prometheus alert rules and enforces the configured performance and recovery budgets.

The workflow retains `test-results` for seven days and `coverage-reports` and `smoke-verification-reports` for 14 days. The latter contains the available load, restore, endurance and quality-gate reports. Check the run for the revision being reviewed; the presence of a workflow does not establish that its checks passed.

The smoke test exercises PostgreSQL, Redis, Kafka, both API replicas, notifications and monitoring. It includes 30 simultaneous requests for one slot, payment replay, duplicate-event handling and unpaid booking expiry.

Locally, the PostgreSQL and Redis integration tests are skipped when Docker is unavailable. Check the skipped count when reading a local test result.
