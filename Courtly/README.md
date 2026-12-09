# Courtly

REST API for managing tennis court reservations. Java 21, Spring Boot 3.5, PostgreSQL.

Users register, log in, browse courts, book a slot, and pay. Admins manage courts and can see all bookings.

## Quick start

```bash
git clone https://github.com/stefankabasaj/Courtly.git
cd Courtly/Courtly
cp .env.example .env
# Configure database credentials, JWT_SECRET and the optional admin account.
docker compose up --build
```

Health check:
```bash
curl http://localhost:8080/api/v1/health
```

Admin account: set `ADMIN_EMAIL` and `ADMIN_PASSWORD` (at least 12 characters) in `.env` before the first start. The app refuses to start with the placeholder `JWT_SECRET` or `ADMIN_PASSWORD` from `.env.example`. The app creates the account on startup. No admin password is stored in the repository.

For setup options, see the [local setup guide](docs/local-setup.md). For a guided reading of the code and its tests, start with the [review guide](docs/review-guide.md).

## Stack

- Java 21, Spring Boot 3.5
- Spring Security with JWT (HMAC, signed with `JWT_SECRET`)
- Spring Data JPA + Hibernate
- PostgreSQL 16, Flyway migrations
- Redis (login rate limit, idempotency keys; append-only file on a volume)
- nginx in front of two app instances
- Kafka + transactional outbox for booking events
- `notification-service`: emails players from those events ([README](notification-service/README.md))
- Prometheus + Grafana: business metrics, alert rules and a dashboard; a request id in every log line
- Docker, Docker Compose
- JUnit 5, Mockito

## API

All protected endpoints need `Authorization: Bearer <token>`.

The full spec is generated from the code: Swagger UI at http://localhost:8080/swagger-ui.html, OpenAPI JSON at http://localhost:8080/v3/api-docs. Both are off with the `prod` profile unless `API_DOCS_ENABLED=true`.

Times are the courts' local time (`APP_TIMEZONE`, default `Europe/Belgrade`) and are sent without an offset, e.g. `2026-11-05T10:00:00`.

### Auth

| Method | Path | Returns |
|---|---|---|
| POST | `/api/v1/auth/register` | 201 user |
| POST | `/api/v1/auth/login` | 200 + token and `expiresAt` (UTC) |
| GET | `/api/v1/users/me` | 200 the logged-in user |

### Courts

| Method | Path | Who |
|---|---|---|
| GET | `/api/v1/courts` | any authenticated user (active courts; admins can add `?includeInactive=true`) |
| GET | `/api/v1/courts/{id}` | any authenticated user |
| GET | `/api/v1/courts/{id}/availability?date=YYYY-MM-DD` | any authenticated user (hourly slots, free or taken) |
| POST | `/api/v1/courts` | admin |
| PUT | `/api/v1/courts/{id}` | admin |
| DELETE | `/api/v1/courts/{id}` | admin (soft delete) |
| PATCH | `/api/v1/courts/{id}/activate` | admin (undo the delete) |

### Bookings

| Method | Path | Who | Notes |
|---|---|---|---|
| POST | `/api/v1/bookings` | user | 1-4h, on the hour, within opening hours (default 07:00-23:00) |
| GET | `/api/v1/bookings/my` | user | own bookings |
| GET | `/api/v1/bookings/{id}` | user/admin | users see own only |
| PATCH | `/api/v1/bookings/{id}/cancel` | user | 2h notice, PENDING only |
| PATCH | `/api/v1/bookings/{id}/admin-cancel` | admin | reason required. A paid booking's payment becomes `REFUNDED` |
| GET | `/api/v1/bookings?page=0&size=20` | admin | all bookings, newest first, max 100 per page |

### Payments

| Method | Path | Who | Notes |
|---|---|---|---|
| POST | `/api/v1/payments/{bookingId}` | booking owner | PENDING bookings only. A declined payment can be retried. Optional `Idempotency-Key` header |
| GET | `/api/v1/payments/booking/{bookingId}` | booking owner / admin | 404 for anyone else |

The payment gateway is simulated and approves about 90% of payments. Payment attempts for the same booking are serialized with a database row lock before the booking status or existing payment is read.

Send an `Idempotency-Key` (e.g. a UUID made when the user clicks "pay") and a repeat of the same request - a double click, a retry after a timeout - gets the first answer back with `Idempotent-Replayed: true`, instead of a second attempt. To try again after a declined payment, use a new key.

Players get an email when a booking is created, confirmed, cancelled or released. Locally they land in Mailpit: http://localhost:8025.

A user can hold at most 3 unpaid (PENDING) bookings at once (`BOOKING_MAX_PENDING_PER_USER`).

A booking has to be paid within `BOOKING_PAYMENT_TIMEOUT` (default 15 minutes) - the deadline is `payBy` in the booking response. Unpaid bookings are then cancelled automatically with the reason `Not paid in time`, which frees the slot.

### Errors

Every error, including 401 and 403 from the security layer, has the same JSON shape:
`status`, `error`, `message`, `path`, `timestamp`, and `fieldErrors` for validation failures (422).
Missing or invalid token: 401. Valid token without the required role: 403. Database or Redis down: 503.

Fields that are null are left out of responses (e.g. `cancellationReason` on a booking that wasn't cancelled).

After 5 failed logins for one email from one IP, 20 for one email from all IPs together, or 20 from one IP, within 15 minutes, login answers 429 with a `Retry-After` header until the window ends. That includes the right password, so the limit can't be used to confirm a guess. Counting the 5 per IP means a stranger can't lock someone out of their account from their own machine.

One IP can create at most 10 accounts per hour (`REGISTER_MAX_PER_IP`); after that `/auth/register` answers 429 with `Retry-After`.
