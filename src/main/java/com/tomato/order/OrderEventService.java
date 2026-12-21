package com.tomato.order;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

@Service
public class OrderEventService {

    private final OrderEventRepository orderEventRepository;
    private final ObjectMapper objectMapper;

    public OrderEventService(OrderEventRepository orderEventRepository, ObjectMapper objectMapper) {
        this.orderEventRepository = orderEventRepository;
        this.objectMapper = objectMapper;
    }

    public OrderEvent record(UUID orderId, String eventType, Map<String, Object> metadata) {
        try {
            String json = objectMapper.writeValueAsString(metadata != null ? metadata : Map.of());
            return orderEventRepository.saveAndFlush(new OrderEvent(orderId, eventType, json));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize order event metadata", e);
        }
    }
}

