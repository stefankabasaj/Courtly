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

## Connection budget and load smoke

Configure `DB_POOL_MAX`, `DB_POOL_MIN` and `DB_POOL_TIMEOUT_MS` per API replica. Defaults are 10, 2 and 5000 ms. For two replicas, allow up to 20 API connections plus migration, maintenance and monitoring headroom. Do not size pools from the number of users alone. Measure connection wait time and database saturation before changing these values.

The isolated Compose smoke test includes 120 authenticated reads in stages of 4, 12 and 4 concurrent workers, checking bounded history and response correctness. The CI artifact `load-smoke-report` contains median, p95, maximum latency and throughput per stage. This is a local regression smoke test, not a production capacity claim. Run longer representative staging workloads before setting SLOs.

Database connection acquisition failures during bearer authentication return HTTP 503 without exposing database details or allowing protected requests through. Prometheus includes alerts for sustained connection waiters and acquisition timeouts. These alerts need a production notification route; local Prometheus alone does not notify an operator.

## Replica replacement

The Compose proxy uses Docker's embedded DNS with a five-second cache and a shared upstream zone. Use nginx 1.27.3 or newer. Connection attempts are bounded to two seconds, and the proxy does not enable retries of already-sent non-idempotent requests. The disposable CI stack removes one API container, checks recovery of authenticated reads, and restores the replica without restarting nginx. This is a recovery check, not proof of zero downtime or cross-host high availability.

When all API replicas stop, the proxy may return 502 (connection failure) or 504 (upstream connection timeout). The smoke test requires either status within a ten-second client deadline; it does not treat the complete outage as healthy.

Valid registration and login requests are counted before password hashing, using shared Redis counters per client IP (AUTH_REGISTRATIONS_PER_MINUTE=10, AUTH_LOGINS_PER_MINUTE=60). The existing failed-login limits remain independent. A fixed 60-second window starts with the first request. Trusted proxy configuration is required; shared NATs may require tuning. Invalid request bodies are not counted by this controller-level limiter. Use edge limits for volumetric traffic and malformed requests.

## Automated restore verification

CI stops application writers after creating representative synthetic records, takes a custom-format PostgreSQL dump, and restores into a newly created database on the disposable PostgreSQL instance. The check compares row counts and deterministic hashes of all application tables (including Flyway history), plus constraints and index definitions. It also detects source changes during verification. The temporary database and private dump files are removed; only a summary containing elapsed time and table count is uploaded. Never run the fixture verifier against production data. It deliberately uses whole-table aggregation suitable only for small fixtures.

For production, use encrypted off-host backups, access-controlled retention, monitored backup freshness, and recovery drills on an independent instance. Document and measure RPO and RTO, verify roles and grants separately, and exercise point-in-time recovery with WAL archiving if required. The CI check is not a production backup schedule or a full infrastructure recovery drill.

## Sustained read smoke

The local CI load script follows the short burst with a paced 30-second authenticated read workload using four workers, targeting at most 20 requests per second. It preserves the same response and tenant checks as the burst. ENDURANCE_SECONDS can be set from 15 to 300 for a disposable local stack. The JSON report records throughput, median/p95/max latency, request errors, and Docker CPU, memory and PID snapshots before and after the workload. A request error, replaced/restarted container or observed OOM fails the test. The resource snapshots are diagnostic, not a memory-leak detector or a production SLO. For capacity and leak analysis, use longer isolated workloads, heap/GC measurements, representative data and infrastructure monitoring. Never target a live production service with this fixture.

Restore verification now uses canonical PostgreSQL session formatting and independently compares each table, column, constraint and index. A mismatch fails the job and reports only affected object names, never row data or hashes. No equivalence check is skipped. The previous aggregate comparison failed without identifying the affected object; the root cause remains subject to the next CI result.

The object-level diagnostics isolated the remaining restore mismatch to CHECK constraints on varchar status and category columns. The verifier now reparses each CHECK definition on an empty temporary table of the same column types, compares the resulting definition and the original validation/inheritance flags, and still fails on missing or changed constraints. This tests the hypothesis that restore changes implicit cast representation, without ignoring enum checks. Full CI is required to confirm it.

A separate PostgreSQL recovery regression job exercises the production-independent fixture before release: varchar enumeration CHECKs, numeric and nullable checks, foreign keys, default values, a partial index and an unvalidated CHECK. It uses the same restore verifier as the full-stack smoke test. The fixture is intentionally small and isolated, without published ports or customer data. The release workflow still requires all reusable CI jobs, including both recovery checks.

## JVM memory and diagnostics

The local Compose Java services have explicit, configurable container memory ceilings so that JVM heap ergonomics do not size themselves against the entire host. The default heap budget is 65 percent of that ceiling, leaving headroom for threads, metaspace, JIT, direct buffers and native memory. The API container limit is 1536m per replica; the notification service uses 768m. These are starting budgets for local and CI fixtures, not measured production sizing. JVM ExitOnOutOfMemoryError terminates the process after a Java heap OOM instead of leaving a partially broken instance running; container-level OOM and native failures still require external monitoring and recovery policy.

Set JAVA_GC_LOGGING to a JVM unified logging option, e.g. -Xlog:gc*,safepoint:stdout:time,uptime,level,tags, to inspect garbage collection under an isolated load test. It defaults to empty. Review logs and the endurance report before adjusting JAVA_OPTS or memory limits. For deeper analysis, record JFR locally on synthetic data; do not publish heap dumps or recordings from customer workloads. These settings are not proof of lower latency or absence of memory leaks.

## Performance quality gate

The full-stack CI now enforces initial absolute budgets: all 120 burst reads must pass, burst p95 <= 750 ms, sustained p95 <= 250 ms, at least 15 successful reads/second over the configured 15–300 second test, zero request errors, stable containers, and a successful restore report. These intentionally generous thresholds catch severe regressions on shared runners; they are not production SLOs or relative baseline comparisons. The release workflow depends on the same CI. A JSON gate report records failed checks without request data. Tighten budgets only after collecting repeated measurements and use representative production-like workloads for capacity planning.

## Error budget monitoring

The provisional backend success target is 99.9% of observed API requests (5xx counted as failures). ApiFastErrorBudgetBurn alerts when both 5-minute and 1-hour error ratios exceed 1.44%, with at least 100 observed requests in the short window. CI runs promtool syntax and synthetic alert tests for high burn, normal traffic and low volume. This is not an externally measured availability SLO: proxy errors, unreachable services and requests that never arrive need independent edge metrics and synthetic probes. Configure Alertmanager delivery and on-call ownership before treating alerts as an operational commitment.

## Container registry access in CI

On December 16, 2026, [CI run 49896260811](https://github.com/stefankabasaj/Courtly/actions/runs/49896260811) recorded Docker Hub HTTP 429 token requests and HTTP 401 image-pull authentication failures. Both Maven verification steps completed, but the API image build and recovery fixture failed; the full-stack smoke test was skipped. This is not a successful release verification.

For trusted pushes and releases, optionally configure repository Actions secrets `DOCKERHUB_USERNAME` and `DOCKERHUB_TOKEN` (a dedicated read-only Docker Hub access token). Configure both or neither. Jobs authenticate with standard input before pulling images; pull-request jobs do not use these credentials. The release workflow explicitly passes only these two secrets to reusable CI. If no secrets are present, anonymous pulls remain enabled and registry limits may still apply.

Never commit registry credentials or paste tokens into logs. A successful rerun of the complete CI workflow, including the recovery fixture and full-stack smoke test, is required to verify the fix.
