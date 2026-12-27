package com.tomato.order;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface OrderEventRepository extends JpaRepository<OrderEvent, UUID> {
    List<OrderEvent> findByOrderIdOrderBySeqAsc(UUID orderId);
    List<OrderEvent> findByOrderIdAndSeqGreaterThanOrderBySeqAsc(UUID orderId, Long seq);

    @Query(value = """
            SELECT COUNT(*) FROM order_events
            WHERE event_type = 'OFFER_CREATED'
              AND metadata->>'batched' = 'true'
            """, nativeQuery = true)
    long countBatchedOffersCreated();
}

