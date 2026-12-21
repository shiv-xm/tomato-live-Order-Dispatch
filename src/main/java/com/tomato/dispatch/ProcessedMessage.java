package com.tomato.dispatch;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "processed_messages")
public class ProcessedMessage {

    @Id
    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Column(nullable = false, length = 100)
    private String consumer;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt = Instant.now();

    protected ProcessedMessage() {
    }

    public ProcessedMessage(UUID messageId, String consumer) {
        this.messageId = messageId;
        this.consumer = consumer;
        this.processedAt = Instant.now();
    }

    public UUID getMessageId() { return messageId; }
    public String getConsumer() { return consumer; }
    public Instant getProcessedAt() { return processedAt; }
}

