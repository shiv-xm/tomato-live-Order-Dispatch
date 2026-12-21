package com.tomato.tracking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.events.OrderRealtimeEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Component
public class OrderEventRedisSubscriber implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(OrderEventRedisSubscriber.class);

    private final ObjectMapper objectMapper;
    private final OrderTrackingRegistry trackingRegistry;

    public OrderEventRedisSubscriber(ObjectMapper objectMapper, OrderTrackingRegistry trackingRegistry) {
        this.objectMapper = objectMapper;
        this.trackingRegistry = trackingRegistry;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            OrderRealtimeEvent event = objectMapper.readValue(json, OrderRealtimeEvent.class);
            trackingRegistry.broadcast(event);
        } catch (IOException e) {
            log.warn("Failed to deserialize Redis Pub/Sub order event: {}", e.getMessage());
        }
    }
}

