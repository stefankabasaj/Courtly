package com.stefankabasaj.courtly.security;

import java.util.UUID;

// Principal populated after token verification and account validation.
public record AuthenticatedUser(UUID userId, String email, String role) {

    public boolean isAdmin() {
        return "ADMIN".equals(role);
    }

    // Administrators may access reservations across accounts.
    public boolean canAccess(UUID ownerId) {
        return isAdmin() || userId.equals(ownerId);
    }
}
