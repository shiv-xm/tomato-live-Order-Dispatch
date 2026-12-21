package com.tomato.order;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OrderEventRepository extends JpaRepository<OrderEvent, UUID> {
    List<OrderEvent> findByOrderIdOrderBySeqAsc(UUID orderId);
    List<OrderEvent> findByOrderIdAndSeqGreaterThanOrderBySeqAsc(UUID orderId, Long seq);
}

