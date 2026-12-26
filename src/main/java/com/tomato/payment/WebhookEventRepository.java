package com.tomato.payment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {
    Optional<WebhookEvent> findByProviderEventId(String providerEventId);
    boolean existsByProviderEventId(String providerEventId);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query(value = """
            INSERT INTO webhook_events (id, provider_event_id, event_type, processing_status, processed_at)
            VALUES (:id, :providerEventId, :eventType, :status, CURRENT_TIMESTAMP)
            ON CONFLICT (provider_event_id) DO NOTHING
            """, nativeQuery = true)
    int tryInsert(
            @Param("id") UUID id,
            @Param("providerEventId") String providerEventId,
            @Param("eventType") String eventType,
            @Param("status") String status
    );

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query(value = """
            UPDATE webhook_events
            SET processing_status = :status,
                processed_at = CURRENT_TIMESTAMP
            WHERE provider_event_id = :providerEventId
            """, nativeQuery = true)
    int updateStatus(@Param("providerEventId") String providerEventId, @Param("status") String status);
}

