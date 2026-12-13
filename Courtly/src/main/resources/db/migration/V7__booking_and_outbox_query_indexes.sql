-- Support ordered expiry batches, user booking history and outbox retention.
CREATE INDEX idx_bookings_pending_expiry
    ON courtly.bookings (created_at, id)
    WHERE status = 'PENDING';

CREATE INDEX idx_bookings_user_history
    ON courtly.bookings (user_id, created_at DESC, id);

CREATE INDEX idx_outbox_published
    ON courtly.outbox_events (published_at)
    WHERE published_at IS NOT NULL;
