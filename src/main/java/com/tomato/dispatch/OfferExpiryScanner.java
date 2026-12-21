package com.tomato.dispatch;

import com.tomato.order.Order;
import com.tomato.order.OrderEventService;
import com.tomato.order.OrderRepository;
import com.tomato.order.OrderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Component
public class OfferExpiryScanner {

    private static final Logger log = LoggerFactory.getLogger(OfferExpiryScanner.class);

    private final DispatchOfferRepository dispatchOfferRepository;
    private final OrderRepository orderRepository;
    private final OrderEventService orderEventService;
    private final OutboxService outboxService;

    public OfferExpiryScanner(
            DispatchOfferRepository dispatchOfferRepository,
            OrderRepository orderRepository,
            OrderEventService orderEventService,
            OutboxService outboxService
    ) {
        this.dispatchOfferRepository = dispatchOfferRepository;
        this.orderRepository = orderRepository;
        this.orderEventService = orderEventService;
        this.outboxService = outboxService;
    }

    @Scheduled(fixedDelayString = "${tomato.dispatch.expiry-scan-interval-ms:1000}")
    @Transactional
    public void expireOffersAndRedispatch() {
        List<DispatchOffer> expired = dispatchOfferRepository.findExpiredPendingForUpdateSkipLocked(100);
        if (expired.isEmpty()) {
            return;
        }

        Instant now = Instant.now();
        for (DispatchOffer offer : expired) {
            offer.setStatus(OfferStatus.EXPIRED);
            offer.setRespondedAt(now);
            dispatchOfferRepository.save(offer);

            orderEventService.record(offer.getOrderId(), "OFFER_EXPIRED", Map.of(
                    "offer_id", offer.getId().toString(),
                    "rider_id", offer.getRiderId().toString(),
                    "expired_at", now.toString()
            ));

            Order order = orderRepository.findById(offer.getOrderId()).orElse(null);
            if (order != null && order.getStatus() == OrderStatus.READY && order.getRiderId() == null) {
                outboxService.enqueue(order.getId(), "OFFER_EXPIRED_REDISPATCH", Map.of(
                        "order_id", order.getId().toString(),
                        "expired_offer_id", offer.getId().toString(),
                        "triggered_at", now.toString()
                ));
            }
        }
        log.info("Expired {} pending dispatch offer(s) and queued re-dispatch where needed", expired.size());
    }
}

