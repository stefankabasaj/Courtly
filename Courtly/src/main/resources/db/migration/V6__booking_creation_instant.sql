-- Existing creation timestamps were stored in the venue's local time.
ALTER TABLE courtly.bookings
    ALTER COLUMN created_at TYPE TIMESTAMPTZ
    USING created_at AT TIME ZONE '${venue_timezone}';
