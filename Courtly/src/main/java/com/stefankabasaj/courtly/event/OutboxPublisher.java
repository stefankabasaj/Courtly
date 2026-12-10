package com.stefankabasaj.courtly.event;

import com.stefankabasaj.courtly.entity.OutboxEvent;
import com.stefankabasaj.courtly.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Publishes pending outbox events to Kafka.
 *
 * A row is marked published after the broker acknowledges it. A crash
 * before the database commit can cause redelivery, so consumers deduplicate
 * by event ID.
 *
 * A transaction-scoped advisory lock prevents concurrent publishing batches.
 * Events are read by creation time and keyed by booking ID. This preserves
 * the send order within a batch, not a strict sequence across clock skew
 * or equal timestamps.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublisher {

    static final int BATCH_SIZE = 100;
    static final long LOCK_KEY = 4_201_001L;   // Shared by every API instance.
    static final Duration KEEP_SENT = Duration.ofDays(7);

    private final OutboxEventRepository outbox;
    private final KafkaTemplate<String, String> kafka;

    @Value("${app.events.topic}")
    private String topic;

    @Scheduled(fixedDelayString = "${app.events.publish-interval-ms:1000}")
    @Transactional
    public void publishPending() {
        if (!outbox.tryLock(LOCK_KEY)) {
            return;
        }

        List<OutboxEvent> batch = outbox.findUnpublished(BATCH_SIZE);
        for (OutboxEvent event : batch) {
            try {
                // Mark published only after Kafka acknowledges the send.
                kafka.send(topic, event.getAggregateId().toString(), event.getPayload())
                        .get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                // Stop this batch on failure; the remaining events stay pending.
                log.warn("Kafka send failed for event {} ({}), retrying next run: {}",
                        event.getId(), event.getEventType(), e.getMessage());
                return;
            }
            event.setPublishedAt(LocalDateTime.now());
        }

        if (!batch.isEmpty()) {
            log.debug("Published {} event(s)", batch.size());
        }
    }

    // Retain published events temporarily for troubleshooting.
    @Scheduled(fixedDelay = 60 * 60 * 1000)
    @Transactional
    public void deleteOldSent() {
        int deleted = outbox.deletePublishedBefore(LocalDateTime.now().minus(KEEP_SENT));
        if (deleted > 0) {
            log.info("Deleted {} sent outbox event(s) older than {}", deleted, KEEP_SENT);
        }
    }
}
