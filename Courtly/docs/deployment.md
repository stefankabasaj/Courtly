# Deployment notes

Courtly is a backend portfolio project. The Compose stack is intended for local development and integration testing, not as a hardened internet-facing deployment.

## Staging checklist

- Verify the exact revision in [CI](https://github.com/stefankabasaj/Courtly/actions), including both Maven test suites and the Compose smoke test.
- Use synthetic data and simulated payments. Keep Mailpit private.
- Generate a unique JWT signing secret and database and admin credentials. Never commit the populated environment file.
- Terminate HTTPS at a trusted reverse proxy. Do not expose PostgreSQL, Redis, Kafka, Mailpit, Grafana or Prometheus directly.
- Restrict administrative operations. For a public reviewer demo, use an isolated database, restrict registration and request rates, and provide a reset strategy.
- Configure durable PostgreSQL storage and backups, Kafka storage and suitable retention. The development Redis and Kafka settings are intentionally ephemeral.
- Review the trusted proxy configuration, CORS policy, login throttling, log retention and monitoring access.
- Review dependencies and run representative load and concurrency tests before accepting real reservations.

## Local verification

Follow the [setup guide](local-setup.md). From the application directory, run:

```sh
./mvnw test
(cd notification-service && ./mvnw test)
./scripts/smoke-test.sh
```

The smoke test creates and removes its own temporary stack. Do not run it against a production environment.

## Recovery and limitations

Back up PostgreSQL and test restoration against a disposable instance. Review Flyway migrations before upgrading; a rollback of the application does not automatically roll back the schema.

Booking data is stored in PostgreSQL. Broker delivery and notification deduplication have different durability requirements; losing Kafka or Redis state can lead to missing or duplicate notifications. See [design notes](decisions.md) for the known crash windows.

No public hosting, external SMTP service or real payment provider is configured in this repository.
