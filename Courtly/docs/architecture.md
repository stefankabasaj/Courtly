# Architecture

[Database model](database.md) · relational schema and constraints.

Courtly is a reservation API with a separate email notification service. The Docker Compose environment runs two API replicas to exercise coordination across processes, not to claim production availability.

## Runtime components

```mermaid
flowchart LR
    Client["API client / Swagger"] --> Proxy["nginx"]
    Proxy --> A["Spring Boot API · replica 1"]
    Proxy --> B["Spring Boot API · replica 2"]
    A --> DB[("PostgreSQL")]
    B --> DB
    A --> Redis[("Redis")]
    B --> Redis
    A --> Kafka["Kafka"]
    B --> Kafka
    Kafka --> Worker["Notification service"]
    Worker --> Redis
    Worker --> Mail["Mailpit · local SMTP"]
    A -. metrics .-> Prom["Prometheus"]
    B -. metrics .-> Prom
    Worker -. metrics .-> Prom
    Prom --> Grafana["Grafana"]
```

PostgreSQL owns reservation and payment state. Redis holds login counters, payment response replay data and notification deduplication markers. Kafka transports booking events; it is not the source of truth for reservations.

## Reservation and event delivery

```mermaid
sequenceDiagram
    participant C as Client
    participant A as Booking API
    participant D as PostgreSQL
    participant P as Outbox publisher
    participant K as Kafka
    participant N as Notification service
    participant M as SMTP
    C->>A: Create reservation
    A->>D: Check availability and insert booking + outbox event
    alt Overlapping reservation
        D-->>A: Exclusion constraint rejects insert
        A-->>C: 409 Conflict
    else Successful transaction
        D-->>A: Commit
        A-->>C: Pending reservation
        P->>D: Read unpublished event
        P->>K: Publish event
        K-->>P: Acknowledge
        P->>D: Mark published
        K->>N: Deliver event
        N->>M: Send email
    end
```

The diagram shows the successful delivery path; retries and duplicate events are possible. A crash after SMTP accepts an email but before its Redis marker is stored can cause another email. The local Kafka and Redis configuration is not designed for durable production operation.

## Where to look in the code

| Concern | Implementation |
| --- | --- |
| Booking rules and authorization | [BookingService](../src/main/java/com/stefankabasaj/courtly/service/BookingService.java) |
| Overlapping bookings | [PostgreSQL exclusion constraint](../src/main/resources/db/migration/V2__fix_admin_password_and_overlap_constraint.sql) |
| Payment serialization | [PaymentService](../src/main/java/com/stefankabasaj/courtly/service/PaymentService.java) |
| Transactional events | [OutboxPublisher](../src/main/java/com/stefankabasaj/courtly/event/OutboxPublisher.java) |
| Local infrastructure | [Compose configuration](../docker-compose.yml) |

## Trade-offs

- One venue timezone and simulated payments keep the domain bounded.
- Database constraints protect booking state even when requests arrive at different replicas.
- At-least-once delivery is intentional. Neither the broker acknowledgement nor Redis deduplication makes email delivery exactly once.
- A public deployment needs TLS, persistent infrastructure, restricted administrative endpoints, and a separate operational review.

See the [design notes](decisions.md) for detailed trade-offs, the [review guide](review-guide.md) for tests and the [setup guide](local-setup.md) to run the application.
