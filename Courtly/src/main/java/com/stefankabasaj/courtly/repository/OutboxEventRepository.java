package com.stefankabasaj.courtly.repository;

import com.stefankabasaj.courtly.entity.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    @Query(value = """
        SELECT * FROM courtly.outbox_events
        WHERE published_at IS NULL
        ORDER BY created_at, id
        LIMIT :limit
        """, nativeQuery = true)
    List<OutboxEvent> findUnpublished(@Param("limit") int limit);

    @Query("SELECT MIN(e.createdAt) FROM OutboxEvent e WHERE e.publishedAt IS NULL")
    Optional<LocalDateTime> oldestUnpublished();

    // The transaction-scoped advisory lock serializes publishing batches across API instances.
    @Query(value = "SELECT pg_try_advisory_xact_lock(:key)", nativeQuery = true)
    boolean tryLock(@Param("key") long key);

    // Clear managed entities after bulk deletion so removed rows are not reused.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM OutboxEvent e WHERE e.publishedAt < :before")
    int deletePublishedBefore(@Param("before") LocalDateTime before);
}
