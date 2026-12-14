package com.stefankabasaj.courtly.repository;

import com.stefankabasaj.courtly.entity.Booking;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BookingRepository extends JpaRepository<Booking, UUID> {

    // Serialize payment attempts before reading either the booking or its payment.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.id = :id")
    Optional<Booking> findByIdForPayment(@Param("id") UUID id);

    // Fetch user and court together to avoid additional queries during response mapping.
    @Query("""
        SELECT b FROM Booking b
        JOIN FETCH b.user
        JOIN FETCH b.court
        WHERE b.id = :id
        """)
    Optional<Booking> findByIdWithDetails(@Param("id") UUID id);

    @Query("""
        SELECT b FROM Booking b
        JOIN FETCH b.user
        JOIN FETCH b.court
        WHERE b.user.id = :userId
        ORDER BY b.createdAt DESC, b.id
        """)
    List<Booking> findByUserIdWithDetails(@Param("userId") UUID userId);

    @Query("""
        SELECT b FROM Booking b JOIN FETCH b.user JOIN FETCH b.court
        WHERE b.user.id = :userId
        ORDER BY b.createdAt DESC, b.id ASC
        """)
    List<Booking> findHistoryFirst(@Param("userId") UUID userId, Pageable limit);

    @Query("""
        SELECT b FROM Booking b JOIN FETCH b.user JOIN FETCH b.court
        WHERE b.user.id = :userId
          AND (b.createdAt < :afterCreatedAt OR (b.createdAt = :afterCreatedAt AND b.id > :afterId))
        ORDER BY b.createdAt DESC, b.id ASC
        """)
    List<Booking> findHistoryAfter(@Param("userId") UUID userId,
                                   @Param("afterCreatedAt") Instant afterCreatedAt,
                                   @Param("afterId") UUID afterId, Pageable limit);

    // Use an explicit count query and a stable tie-breaker for pagination.
    @Query(
        value      = "SELECT b FROM Booking b JOIN FETCH b.user JOIN FETCH b.court ORDER BY b.createdAt DESC, b.id",
        countQuery = "SELECT COUNT(b) FROM Booking b"
    )
    Page<Booking> findAllWithDetails(Pageable pageable);

    // Half-open time ranges overlap only when both strict inequalities hold.
    @Query("""
        SELECT COUNT(b) > 0
        FROM Booking b
        WHERE b.court.id  = :courtId
          AND b.status   <> 'CANCELLED'
          AND b.startTime < :endTime
          AND b.endTime   > :startTime
        """)
    boolean existsOverlappingBooking(
            @Param("courtId")   UUID courtId,
            @Param("startTime") LocalDateTime startTime,
            @Param("endTime")   LocalDateTime endTime
    );

    // Active reservations intersecting the availability window.
    @Query("""
        SELECT b FROM Booking b
        WHERE b.court.id  = :courtId
          AND b.status   <> :cancelled
          AND b.startTime < :to
          AND b.endTime   > :from
        """)
    List<Booking> findActiveOverlapping(
            @Param("courtId")   UUID courtId,
            @Param("from")      LocalDateTime from,
            @Param("to")        LocalDateTime to,
            @Param("cancelled") Booking.BookingStatus cancelled
    );

    // Lock expired unpaid reservations without waiting for other expiry workers.
    @Query(value = """
        SELECT id FROM courtly.bookings
        WHERE status = 'PENDING'
          AND created_at <= :cutoff
        ORDER BY created_at, id
        LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """, nativeQuery = true)
    List<UUID> lockExpiredPendingIds(@Param("cutoff") Instant cutoff, @Param("limit") int limit);

    @Query("""
        SELECT b FROM Booking b
        JOIN FETCH b.user
        JOIN FETCH b.court
        WHERE b.id IN :ids
        """)
    List<Booking> findAllByIdWithDetails(@Param("ids") List<UUID> ids);
}
