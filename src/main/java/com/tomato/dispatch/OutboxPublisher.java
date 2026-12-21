package com.tomato.dispatch;

import com.tomato.config.RabbitMQConfig;
import com.tomato.config.TomatoProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int MAX_RETRIES = 10;

    private final OutboxEventRepository outboxEventRepository;
    private final RabbitTemplate rabbitTemplate;
    private final int batchSize;

    public OutboxPublisher(
            OutboxEventRepository outboxEventRepository,
            RabbitTemplate rabbitTemplate,
            TomatoProperties properties
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.rabbitTemplate = rabbitTemplate;
        this.batchSize = properties.dispatch().outboxBatchSize();
    }

    @Scheduled(fixedDelayString = "${tomato.dispatch.outbox-poll-interval-ms:500}")
    @Transactional
    public void publishPendingEvents() {
        List<OutboxEvent> batch = outboxEventRepository.findPendingForUpdateSkipLocked(batchSize);
        if (batch.isEmpty()) {
            return;
        }

        Instant now = Instant.now();
        for (OutboxEvent event : batch) {
            try {
                DispatchMessage msg = new DispatchMessage(
                        event.getId(),
                        event.getAggregateId(),
                        event.getEventType(),
                        event.getCreatedAt()
                );
                rabbitTemplate.convertAndSend(
                        RabbitMQConfig.DISPATCH_EXCHANGE,
                        RabbitMQConfig.DISPATCH_ROUTING_KEY,
                        msg,
                        message -> {
                            message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                            message.getMessageProperties().setMessageId(event.getId().toString());
                            return message;
                        }
                );
                event.markPublished(now);
            } catch (Exception e) {
                long backoffSeconds = Math.min(60, 1L << Math.min(event.getRetryCount(), 6));
                event.recordFailure(now.plusSeconds(backoffSeconds), MAX_RETRIES);
                log.warn("Failed to publish outbox event {} (attempt {}): {}",
                        event.getId(), event.getRetryCount(), e.getMessage());
            }
        }
        outboxEventRepository.saveAll(batch);
    }
}

