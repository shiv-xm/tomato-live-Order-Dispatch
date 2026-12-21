package com.tomato.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_events")
public class WebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "provider_event_id", nullable = false, unique = true, length = 255)
    private String providerEventId;

    @Column(name = "event_type", nullable = false, length = 128)
    private String eventType;

    @Column(name = "processing_status", nullable = false, length = 32)
    private String processingStatus;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt = Instant.now();

    protected WebhookEvent() {
    }

    public WebhookEvent(String providerEventId, String eventType, String processingStatus) {
        this.providerEventId = providerEventId;
        this.eventType = eventType;
        this.processingStatus = processingStatus;
        this.processedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getProviderEventId() { return providerEventId; }
    public String getEventType() { return eventType; }
    public String getProcessingStatus() { return processingStatus; }
    public Instant getProcessedAt() { return processedAt; }
}

