package com.tomato.tracking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.events.OrderRealtimeEvent;
import com.tomato.config.TomatoProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class RealtimeEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(RealtimeEventPublisher.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final String channel;

    public RealtimeEventPublisher(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            TomatoProperties properties
    ) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.channel = properties.dispatch().redisPubsubChannel();
    }

    public void publishAfterCommit(UUID orderId, Long seq, String eventType, Map<String, Object> payload) {
        OrderRealtimeEvent event = new OrderRealtimeEvent(orderId, seq, eventType, payload, Instant.now());
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publishNow(event);
                }
            });
        } else {
            publishNow(event);
        }
    }

    public void publishNow(OrderRealtimeEvent event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            redisTemplate.convertAndSend(channel, json);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize realtime event {} for order {}", event.eventType(), event.orderId(), e);
        } catch (Exception e) {
            log.warn("Failed to publish realtime event {} for order {} to Redis: {}",
                    event.eventType(), event.orderId(), e.getMessage());
        }
    }
}

