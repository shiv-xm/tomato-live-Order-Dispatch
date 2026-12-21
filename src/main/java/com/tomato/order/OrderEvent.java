package com.tomato.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "order_events")
public class OrderEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(insertable = false, updatable = false)
    private Long seq;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected OrderEvent() {
    }

    public OrderEvent(UUID orderId, String eventType, String metadata) {
        this.orderId = orderId;
        this.eventType = eventType;
        this.metadata = metadata != null ? metadata : "{}";
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Long getSeq() { return seq; }
    public UUID getOrderId() { return orderId; }
    public String getEventType() { return eventType; }
    public String getMetadata() { return metadata; }
    public Instant getCreatedAt() { return createdAt; }
}

