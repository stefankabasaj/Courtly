# Database model

PostgreSQL is the authority for reservations and simulated payments. The diagram shows the relationships created by Flyway migrations V1–V7.

```mermaid
erDiagram
    USERS ||--o{ BOOKINGS : reserves
    COURTS ||--o{ BOOKINGS : hosts
    BOOKINGS ||--o| PAYMENTS : has

    USERS {
        uuid id PK
        string email UK
    }
    COURTS {
        uuid id PK
        string name UK
    }
    BOOKINGS {
        uuid id PK
        uuid user_id FK
        uuid court_id FK
        timestamp start_time
        timestamp end_time
        string status
    }
    PAYMENTS {
        uuid id PK
        uuid booking_id FK, UK
        string status
    }
    OUTBOX_EVENTS {
        uuid id PK
        uuid aggregate_id
        string event_type
        timestamp published_at
    }
```

The outbox's aggregate ID refers to the booking in application code; it is not a database foreign key. Outbox records can be retained or deleted independently of the booking.

## Constraints that matter

| Invariant | Database protection |
| --- | --- |
| A user email and court name are unique | Unique constraints in V1 |
| An active reservation cannot overlap another on the same court | PostgreSQL exclusion constraint in V2 |
| A booking has at most one payment row | Unique constraint on `payments.booking_id` |
| Booking and event creation commit together | Application transaction with mandatory propagation for the outbox write |

Redis keys and Kafka topics are not relational tables. See [architecture](architecture.md) for their roles and [design notes](decisions.md) for the remaining failure windows.

## Query indexes

V7 indexes the pending booking expiry queue by creation time and ID, booking history by user and creation time, and published outbox records by publication time. These indexes match the scheduler, history and retention queries; actual performance depends on data distribution and should be measured on representative data.

## Source

The [Flyway migrations](../src/main/resources/db/migration/) define the full schema. The diagrams intentionally omit non-key fields and indexes so the relationships remain readable.
