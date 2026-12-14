-- Supports chronological administrative listing without a full sort.
CREATE INDEX idx_bookings_admin_history ON courtly.bookings (created_at DESC, id);
