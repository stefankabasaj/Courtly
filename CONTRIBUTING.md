# Contributing to Courtly

Courtly contains a Spring Boot API and a separate notification service. Both Maven projects live inside `Courtly/`; GitHub Actions configuration lives at the repository root.

## Set up the project

Follow the [local setup guide](Courtly/docs/local-setup.md). It covers environment variables, Docker Compose and running the API from an IDE.

For a first look at the code, use the [review guide](Courtly/docs/review-guide.md). The [design notes](Courtly/docs/decisions.md) explain the tradeoffs behind the booking and payment flows.

## Make a change

Create a short-lived branch from the current `main`, such as `fix/payment-timeout` or `docs/setup-guide`. Keep each pull request focused on one problem and describe the resulting behavior.

Use a commit message that explains the change, for example:

```text
fix: reject payments after the booking deadline
test: cover concurrent payment retries
docs: clarify local setup
```

## Verify the relevant behavior

From the repository root:

```bash
cd Courtly
./mvnw test
(cd notification-service && ./mvnw test)
```

The PostgreSQL and Redis integration tests need a running Docker daemon. Without Docker, those tests are skipped; report skipped tests in the pull request rather than treating the run as full integration coverage.

For changes involving booking flows, database constraints, messaging or container configuration, also run:

```bash
./scripts/smoke-test.sh
```

The smoke test needs Docker Compose, Bash, `curl`, `jq` and `openssl`. It starts a temporary stack, exercises both API replicas, and removes its containers and volumes afterward. See the [setup guide](Courtly/docs/local-setup.md#smoke-test) for required ports.

Documentation-only changes need a check of links, commands and the behavior they describe.

## Keep these boundaries clear

- Controllers handle HTTP input and output; services own business rules and transactions.
- Read related entities within a transaction, using fetch joins when the response needs them. The payment lookup deliberately locks only the booking row.
- Keep booking changes and their outbox events in the same transaction. Email delivery happens in the notification service.
- Add a regression test when fixing a bug, including concurrency or database tests when those are part of the failure.
- Add a new Flyway migration for schema changes; do not edit migrations already applied to a database.
- Keep `.env`, credentials, database dumps and generated build output out of commits. Use the checked-in example environment file to document new settings.

## Open a pull request

Explain the problem, what changed and how you checked it. Include relevant failure cases and any tests you could not run. Update the setup or design notes when the change affects how the project runs or behaves.
