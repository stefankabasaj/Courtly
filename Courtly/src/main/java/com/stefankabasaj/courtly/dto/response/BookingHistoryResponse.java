package com.stefankabasaj.courtly.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BookingHistoryResponse(List<BookingResponse> content, Cursor nextCursor) {
    public record Cursor(Instant createdAt, UUID id) {}
}
