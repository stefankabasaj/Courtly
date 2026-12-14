package com.stefankabasaj.courtly.repository;

import com.stefankabasaj.courtly.entity.Court;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CourtRepository extends JpaRepository<Court, UUID> {

    // Shared locks allow concurrent bookings, but exclude court configuration changes.
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT c FROM Court c WHERE c.id = :id")
    Optional<Court> findForBooking(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Court c WHERE c.id = :id")
    Optional<Court> findForUpdate(@Param("id") UUID id);

    List<Court> findAllByActiveTrue();

    List<Court> findAllByOrderByNameAsc();

    boolean existsByName(String name);

    // for updates: lets a court keep its own name but not take another's
    boolean existsByNameAndIdNot(String name, UUID id);
}
